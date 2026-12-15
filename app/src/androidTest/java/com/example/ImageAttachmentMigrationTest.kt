package com.example

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.AppDatabase
import com.example.data.local.MIGRATION_2_3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageAttachmentMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate2To3_addsAttachmentsJsonColumnDefaultingToEmptyArray() {
        helper.createDatabase(TEST_DB, 2).apply {
            execSQL(
                """
                INSERT INTO chat_sessions (
                    id, title, platformId, modelName, createdAt, updatedAt, tagsJson, isBookmarked, customNotes
                ) VALUES (
                    'sess-1', 'Test Session', 'chatgpt', 'ChatGPT', 1000, 2000, '[]', 0, ''
                )
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO chat_messages (
                    id, sessionId, role, content, timestamp, modelTag, direction, reasoning, codeSnippetsJson, orderIndex
                ) VALUES (
                    'msg-1', 'sess-1', 'USER', 'hello', 3000, NULL, 'LTR', NULL, '[]', 0
                )
                """.trimIndent()
            )
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_2_3)
        try {
            migratedDb.query("SELECT attachmentsJson FROM chat_messages WHERE id = 'msg-1'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("[]", cursor.getString(0))
            }
        } finally {
            migratedDb.close()
        }
    }

    companion object {
        private const val TEST_DB = "image-attachment-migration-test-db"
    }
}
