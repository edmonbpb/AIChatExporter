package com.example.provider

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.InMemoryKeyStorage
import com.example.data.local.AppDatabase
import com.example.data.remote.provider.Clock
import com.example.data.remote.provider.CredentialOrigin
import com.example.data.remote.provider.ProviderId
import com.example.data.secure.GEMINI_KEY_NAME
import com.example.data.secure.KeyStorage
import com.example.data.secure.LegacyGeminiKeyMigrator
import com.example.data.secure.PlainKeyStorage
import com.example.data.secure.ProviderKeyStorage
import com.example.data.secure.READER_KEY_NAME
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacyGeminiKeyMigrationTest {

    private lateinit var application: Application
    private lateinit var db: AppDatabase
    private val fixedClock = object : Clock {
        override fun nowEpochMs(): Long = 5_000L
        override fun nanoTime(): Long = 5_000_000_000L
    }

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(application, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun migratesLegacyGeminiKey_erasesOldCopies_andLeavesReaderKeyUntouched() = runTest {
        val secrets = InMemoryKeyStorage()
        val clear = PlainKeyStorage(application)
        clear.write(GEMINI_KEY_NAME, "AIza-from-clear")
        clear.write(READER_KEY_NAME, "reader-keep-me")
        secrets.write(READER_KEY_NAME, "reader-secret-keep")

        val migrator = LegacyGeminiKeyMigrator(
            db = db,
            secrets = secrets,
            clear = clear,
            clock = fixedClock,
            uuidGenerator = { "legacy-uuid-1" }
        )

        val migrated = migrator.migrateIfNeeded()
        assertNotNull(migrated)
        assertEquals("legacy-uuid-1", migrated!!.keyRecordId)
        assertEquals(CredentialOrigin.LEGACY_GEMINI.name, migrated.origin)
        assertEquals("AIza-from-clear", ProviderKeyStorage(secrets).read("legacy-uuid-1"))
        assertEquals("", clear.read(GEMINI_KEY_NAME))
        assertEquals("", secrets.read(GEMINI_KEY_NAME))
        assertEquals("reader-keep-me", clear.read(READER_KEY_NAME))
        assertEquals("reader-secret-keep", secrets.read(READER_KEY_NAME))
        assertEquals(ProviderId.GEMINI.id, db.providerKeyDao().getPreferenceSync()?.activeProviderId)
        assertEquals("legacy-uuid-1", db.providerKeyDao().getSelectionSync(ProviderId.GEMINI.id)?.keyRecordId)
    }

    @Test
    fun whenBothStoresAliasSameFile_doesNotEraseNamedCopy() = runTest {
        val aliased = PlainKeyStorage(application)
        aliased.write(GEMINI_KEY_NAME, "AIza-aliased")

        val migrator = LegacyGeminiKeyMigrator(
            db = db,
            secrets = aliased,
            clear = aliased,
            clock = fixedClock,
            uuidGenerator = { "legacy-uuid-alias" }
        )

        val migrated = migrator.migrateIfNeeded()
        assertNotNull(migrated)
        assertEquals("AIza-aliased", ProviderKeyStorage(aliased).read("legacy-uuid-alias"))
        assertEquals("AIza-aliased", aliased.read(GEMINI_KEY_NAME))
    }

    @Test
    fun whenReadBackFails_doesNotInsertRoomRecordOrEraseLegacyKey() = runTest {
        val failingSecrets = object : KeyStorage {
            override val backingFile = "failing"
            override val isEncrypted = true
            override fun read(name: String): String = ""
            override fun write(name: String, value: String) {}
        }
        val clear = PlainKeyStorage(application)
        clear.write(GEMINI_KEY_NAME, "AIza-must-not-lose")

        val migrator = LegacyGeminiKeyMigrator(
            db = db,
            secrets = failingSecrets,
            clear = clear,
            clock = fixedClock,
            uuidGenerator = { "should-not-exist" }
        )

        val migrated = migrator.migrateIfNeeded()
        assertNull(migrated)
        assertNull(db.providerKeyDao().getKeyById("should-not-exist"))
        assertEquals("AIza-must-not-lose", clear.read(GEMINI_KEY_NAME))
    }
}
