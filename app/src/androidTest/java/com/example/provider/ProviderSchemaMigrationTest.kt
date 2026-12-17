package com.example.provider

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.AppDatabase
import com.example.data.local.MIGRATION_1_2
import com.example.data.local.MIGRATION_2_3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProviderSchemaMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate1To2_preservesDistillationsAndValidatesProviderSchema() {
        helper.createDatabase(TEST_DB, 1).apply {
            execSQL(
                """
                INSERT INTO chat_sessions (
                    id, title, platformId, modelName, createdAt, updatedAt, tagsJson, isBookmarked, customNotes
                ) VALUES (
                    'sess-1', 'Test Session', 'gemini', 'gemini-pro', 1000, 2000, '[]', 0, ''
                )
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO ai_distillations (
                    id, sessionId, type, title, content, modelUsed, createdAt
                ) VALUES (
                    'dist-1', 'sess-1', 'SUMMARY', 'Summary Title', 'Distilled body', 'gemini-3.6-flash', 1500
                )
                """.trimIndent()
            )
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(TEST_DB, 2, true, MIGRATION_1_2)
        migratedDb.close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, TEST_DB)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
        try {
            val cursor = roomDb.openHelper.readableDatabase.query(
                "SELECT id, modelUsed, providerId, keyRecordId, requestedModel, operationId FROM ai_distillations WHERE id = 'dist-1'"
            )
            cursor.use {
                assertEquals(true, it.moveToFirst())
                assertEquals("gemini-3.6-flash", it.getString(1))
                assertNull(it.getString(2))
                assertNull(it.getString(3))
                assertNull(it.getString(4))
                assertNull(it.getString(5))
            }
        } finally {
            roomDb.close()
        }
    }

    companion object {
        private const val TEST_DB = "migration-test-db"
    }
}
