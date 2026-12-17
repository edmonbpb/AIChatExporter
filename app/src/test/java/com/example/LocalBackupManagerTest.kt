package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupManager
import com.example.data.local.AppDatabase
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.domain.backup.BackupFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The local backup road: files under the app's private `filesDir/backups`, no Drive, no network.
 * Round trip, the newer-local rule, the ten-file cap, and the daily due date are all witnessed here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalBackupManagerTest {

    private lateinit var application: Application
    private lateinit var db: AppDatabase
    private lateinit var manager: BackupManager

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        application.getSharedPreferences("local_backup", Context.MODE_PRIVATE).edit().clear().commit()
        File(application.filesDir, "backups").deleteRecursively()
        db = Room.inMemoryDatabaseBuilder(application, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        manager = BackupManager(application, db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun session(id: String, updatedAt: Long) = ChatSessionEntity(
        id = id,
        title = "گفتگوی $id",
        platformId = "chatgpt",
        modelName = "chatgpt",
        createdAt = 1_700_000_000_000L,
        updatedAt = updatedAt,
        tagsJson = "[]"
    )

    private fun message(sessionId: String) = ChatMessageEntity(
        id = "m-$sessionId",
        sessionId = sessionId,
        role = "USER",
        content = "سلام",
        timestamp = 1_730_000_000_000L,
        modelTag = null,
        direction = "RTL",
        reasoning = null,
        codeSnippetsJson = "[]",
        orderIndex = 0
    )

    private fun backupFiles(): List<File> =
        File(application.filesDir, "backups").listFiles()
            ?.filter { BackupFormat.isBackupFile(it.name) }
            .orEmpty()

    @Test
    fun aBackupWritesOneJsonFileUnderFilesDir() = runBlocking {
        db.chatDao().saveFullSession(session("s1", 100), listOf(message("s1")))

        val outcome = manager.backUp()

        assertTrue(outcome.message, outcome.ok)
        assertFalse(outcome.accessRefused)
        assertEquals(1, backupFiles().size)
        assertNotNull(manager.lastBackupDate())
    }

    @Test
    fun restoreBringsBackADeletedConversation() = runBlocking {
        db.chatDao().saveFullSession(session("s1", 100), listOf(message("s1")))
        assertTrue(manager.backUp().ok)

        db.chatDao().deleteSession("s1")
        assertTrue(db.chatDao().getAllSessions().first().isEmpty())

        val outcome = manager.restoreLatest()

        assertTrue(outcome.message, outcome.ok)
        val restored = db.chatDao().getAllSessions().first()
        assertEquals(listOf("s1"), restored.map { it.id })
        assertEquals(listOf("m-s1"), db.chatDao().getMessagesForSessionSync("s1").map { it.id })
    }

    @Test
    fun restoreNeverOverwritesAStrictlyNewerLocalSession() = runBlocking {
        db.chatDao().saveFullSession(session("s1", 100), listOf(message("s1")))
        assertTrue(manager.backUp().ok)

        // The user keeps working on s1 after the backup was taken.
        db.chatDao().saveFullSession(session("s1", 200), listOf(message("s1")))

        val outcome = manager.restoreLatest()

        assertFalse("the backup is older than the local row", outcome.ok)
        assertEquals(200L, db.chatDao().getAllSessions().first().single().updatedAt)
    }

    @Test
    fun pruningKeepsOnlyTheNewestTenBackups() = runBlocking {
        val dir = File(application.filesDir, "backups").apply { mkdirs() }
        repeat(12) { index ->
            File(dir, "aichatexporter-backup-20260101-0000${index.toString().padStart(2, '0')}.json")
                .writeText("{}", Charsets.UTF_8)
        }
        db.chatDao().saveFullSession(session("s1", 100), listOf(message("s1")))

        assertTrue(manager.backUp().ok)

        assertEquals(10, backupFiles().size)
        assertTrue("the oldest files are the ones removed", File(dir, "aichatexporter-backup-20260101-000000.json").exists().not())
    }

    @Test
    fun theDailyRunIsDueUntilItHasRunToday() {
        assertTrue("a fresh install has never backed up", manager.isDue())
        manager.rememberRun()
        assertFalse(manager.isDue())
    }

    @Test
    fun restoringWithNoBackupOnDiskSaysSoAndTouchesNothing() = runBlocking {
        db.chatDao().saveFullSession(session("s1", 100), listOf(message("s1")))

        val outcome = manager.restoreLatest()

        assertFalse(outcome.ok)
        assertEquals(listOf("s1"), db.chatDao().getAllSessions().first().map { it.id })
    }
}