package com.example.provider

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.InMemoryKeyStorage
import com.example.data.local.AppDatabase
import com.example.data.remote.provider.ProviderId
import com.example.data.repository.RoomProviderKeyRepository
import com.example.data.secure.ProviderKeyStorage
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProviderSecretIsolationTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun providerKeyStorage_usesOpaqueNamesOnly_andVerifiesTrimmedReadBack() {
        val raw = InMemoryKeyStorage()
        val storage = ProviderKeyStorage(raw)

        assertTrue(storage.write("uuid-123", "  sk-secret-value-999  "))
        assertEquals("sk-secret-value-999", storage.read("uuid-123"))
        assertEquals(listOf("llm_key_uuid-123"), raw.written)

        storage.delete("uuid-123")
        assertEquals("", storage.read("uuid-123"))
    }

    @Test
    fun roomTables_neverPersistRawSecretValue() = runTest {
        val raw = InMemoryKeyStorage()
        val keyStorage = ProviderKeyStorage(raw)
        val repo = RoomProviderKeyRepository(db, keyStorage, uuidGenerator = { "uuid-isolated" })

        val secret = "AIzaSySuperSecretTokenValue12345"
        repo.addKey(ProviderId.GEMINI, "Work Key", secret)

        val sqlite = db.openHelper.readableDatabase
        val tables = listOf(
            "provider_keys",
            "provider_preferences",
            "provider_key_selections",
            "provider_models",
            "provider_scans",
            "provider_probe_observations",
            "provider_key_quotas"
        )
        for (table in tables) {
            sqlite.query("SELECT * FROM $table").use { cursor ->
                while (cursor.moveToNext()) {
                    for (col in 0 until cursor.columnCount) {
                        val value = cursor.getString(col).orEmpty()
                        assertFalse("Secret leaked into $table", value.contains(secret))
                    }
                }
            }
        }
    }
}
