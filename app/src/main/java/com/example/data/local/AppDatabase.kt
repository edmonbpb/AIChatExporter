package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        AIDistillationEntity::class,
        ExportRecordEntity::class,
        ProviderKeyEntity::class,
        ProviderPreferenceEntity::class,
        ProviderKeySelectionEntity::class,
        ProviderModelEntity::class,
        ProviderScanEntity::class,
        ProviderProbeObservationEntity::class,
        ProviderKeyQuotaEntity::class
    ],
    version = 3,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun chatDao(): ChatDao
    abstract fun distillationDao(): DistillationDao
    abstract fun exportDao(): ExportDao
    abstract fun providerKeyDao(): ProviderKeyDao
    abstract fun providerModelDao(): ProviderModelDao
    abstract fun providerScanDao(): ProviderScanDao
    abstract fun providerQuotaDao(): ProviderQuotaDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "aichat_exporter.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
