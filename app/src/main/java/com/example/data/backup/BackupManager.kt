package com.example.data.backup

import android.content.Context
import android.util.Log
import com.example.data.local.AppDatabase
import com.example.domain.backup.BackupFormat
import com.example.domain.backup.BackupPayload
import com.example.domain.backup.planRestore
import com.example.domain.exporter.DocumentExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

/**
 * One backup, one file, one folder - on this device only. Files are written to the app's private
 * internal storage (`filesDir/backups`), never to Google Drive, so nothing leaves the phone.
 *
 * The restore rule is unchanged and is the one that must never cost the user a conversation: a
 * backup file replaces a local session only when it is strictly newer, and a session the file has
 * never seen is left untouched. The newest ten files are kept; older ones are pruned after each run.
 */
internal class BackupManager(
    context: Context,
    private val db: AppDatabase
) {
    data class Outcome(val ok: Boolean, val message: String, val accessRefused: Boolean = false)

    private val prefs = context.getSharedPreferences("local_backup", Context.MODE_PRIVATE)

    /** The folder that holds every backup file, one per run. */
    private val backupDir: File = File(context.filesDir, BACKUP_DIR_NAME)

    fun lastBackupDate(): String? = prefs.getString(KEY_LAST_DATE, null)

    /** The automatic run happens on the first open of a local calendar day. */
    fun isDue(now: Long = System.currentTimeMillis()): Boolean =
        BackupFormat.shouldAutoBackUp(lastBackupDate(), BackupFormat.localDate(now, ZoneId.systemDefault()))

    fun rememberRun(now: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_LAST_DATE, BackupFormat.localDate(now, ZoneId.systemDefault()))
            .apply()
    }

    suspend fun backUp(): Outcome = withContext(Dispatchers.IO) {
        try {
            if (!backupDir.exists() && !backupDir.mkdirs()) {
                return@withContext Outcome(false, "پوشهٔ پشتیبان ساخته نشد؛ حافظهٔ داخلی برنامه در دسترس نیست.")
            }

            val sessions = db.chatDao().getAllSessions().first()
            val messages = sessions.flatMap { db.chatDao().getMessagesForSessionSync(it.id) }
            val distillations = sessions.flatMap { db.distillationDao().getDistillationsForSessionSync(it.id) }
            val records = db.exportDao().getAllExportRecords().first()
            val json = BackupPayload(sessions, messages, distillations, records).toJson()
            val name = BackupFormat.fileName()

            File(backupDir, name).writeText(json, Charsets.UTF_8)
            pruneOldBackups()
            rememberRun()
            val size = DocumentExporter.formatFileSize(json.toByteArray(Charsets.UTF_8).size.toLong())
            Outcome(true, "پشتیبان در حافظهٔ داخلی برنامه ذخیره شد: $name ($size).")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LOG_TAG, "local backup failed", e)
            Outcome(false, "پشتیبان‌گیری انجام نشد؛ دوباره تلاش کن.")
        }
    }

    suspend fun restoreLatest(): Outcome = withContext(Dispatchers.IO) {
        try {
            val latest = backupFiles().maxByOrNull { it.name }
                ?: return@withContext Outcome(false, "هیچ پشتیبانی در حافظهٔ داخلی برنامه پیدا نشد.")
            val payload = BackupPayload.fromJson(latest.readText(Charsets.UTF_8))
                ?: return@withContext Outcome(false, "فایل پشتیبان قابل خواندن نبود؛ چیزی روی گوشی تغییر نکرد.")

            val localUpdatedAt = db.chatDao().getAllSessions().first().associate { it.id to it.updatedAt }
            val toWrite = planRestore(payload) { id -> localUpdatedAt[id] }
            toWrite.forEach { session ->
                db.chatDao().saveFullSession(session, payload.messages.filter { it.sessionId == session.id })
                payload.distillations.filter { it.sessionId == session.id }
                    .forEach { db.distillationDao().insertDistillation(it) }
            }
            val restored = toWrite.size
            // Export records are history, not conversation: a row that already exists stays as it is.
            payload.exportRecords.forEach { record ->
                // `runCatching` catches Throwable, and a cancelled restore is a Throwable too, so the
                // cancellation is handed back. Every other complaint from the history table stays ignored.
                runCatching { db.exportDao().insertExportRecord(record) }
                    .onFailure { error -> if (error is CancellationException) throw error }
            }

            if (restored == 0) {
                Outcome(false, "فایلِ پشتیبان از گفتگوهای گوشی تو تازه‌تر نبود؛ چیزی تغییر نکرد.")
            } else {
                Outcome(true, "از پشتیبانِ ${latest.name}، $restored گفتگو بازگردانی شد.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LOG_TAG, "local restore failed", e)
            Outcome(false, "بازگردانی انجام نشد؛ چیزی روی گوشی تغییر نکرد.")
        }
    }

    /** Every file in the folder that carries this app's backup name. */
    private fun backupFiles(): List<File> =
        backupDir.listFiles()?.filter { BackupFormat.isBackupFile(it.name) }.orEmpty()

    /** Keeps the newest [MAX_BACKUPS] files (names sort by timestamp) and deletes the rest. */
    private fun pruneOldBackups() {
        backupFiles().sortedBy { it.name }.dropLast(MAX_BACKUPS).forEach { it.delete() }
    }

    private companion object {
        const val LOG_TAG = "BackupManager"
        const val BACKUP_DIR_NAME = "backups"
        const val MAX_BACKUPS = 10
        const val KEY_LAST_DATE = "last_backup_date"
    }
}