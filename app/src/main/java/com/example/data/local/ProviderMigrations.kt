package com.example.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `ai_distillations` ADD COLUMN `providerId` TEXT")
        db.execSQL("ALTER TABLE `ai_distillations` ADD COLUMN `keyRecordId` TEXT")
        db.execSQL("ALTER TABLE `ai_distillations` ADD COLUMN `requestedModel` TEXT")
        db.execSQL("ALTER TABLE `ai_distillations` ADD COLUMN `operationId` TEXT")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `provider_keys` (
                `key_record_id` TEXT NOT NULL,
                `provider_id` TEXT NOT NULL,
                `label` TEXT NOT NULL,
                `origin` TEXT NOT NULL,
                `enabled` INTEGER NOT NULL,
                `is_encrypted` INTEGER NOT NULL,
                `pending_delete` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`key_record_id`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_keys_provider_id` ON `provider_keys` (`provider_id`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `provider_preferences` (
                `id` INTEGER NOT NULL,
                `active_provider_id` TEXT,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `provider_key_selections` (
                `provider_id` TEXT NOT NULL,
                `key_record_id` TEXT,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`provider_id`),
                FOREIGN KEY(`key_record_id`) REFERENCES `provider_keys`(`key_record_id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_key_selections_key_record_id` ON `provider_key_selections` (`key_record_id`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `provider_models` (
                `key_record_id` TEXT NOT NULL,
                `model_id` TEXT NOT NULL,
                `provider_id` TEXT NOT NULL,
                `display_name` TEXT,
                `lifecycle` TEXT NOT NULL,
                `capability_source` TEXT NOT NULL,
                `supports_generate` INTEGER NOT NULL,
                `input_token_limit` INTEGER,
                `output_token_limit` INTEGER,
                `pricing_class` TEXT NOT NULL,
                `pricing_source` TEXT,
                `pricing_checked_at` INTEGER,
                `is_text_candidate` INTEGER NOT NULL,
                `exclusion_reason` TEXT,
                `usable` INTEGER NOT NULL,
                `rank` INTEGER,
                `rank_latency_ms` INTEGER,
                `cooldown_until_epoch_ms` INTEGER,
                `consecutive_failures` INTEGER NOT NULL,
                `discovered_at` INTEGER NOT NULL,
                `last_probed_at` INTEGER,
                PRIMARY KEY(`key_record_id`, `model_id`),
                FOREIGN KEY(`key_record_id`) REFERENCES `provider_keys`(`key_record_id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_models_key_record_id` ON `provider_models` (`key_record_id`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `provider_scans` (
                `scan_id` TEXT NOT NULL,
                `key_record_id` TEXT NOT NULL,
                `provider_id` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `started_at` INTEGER NOT NULL,
                `finished_at` INTEGER,
                `discovered_count` INTEGER NOT NULL,
                `usable_count` INTEGER NOT NULL,
                `error_kind` TEXT,
                `paid_auth_cap` INTEGER,
                `paid_auth_confirmed_at` INTEGER,
                PRIMARY KEY(`scan_id`),
                FOREIGN KEY(`key_record_id`) REFERENCES `provider_keys`(`key_record_id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_scans_key_record_id` ON `provider_scans` (`key_record_id`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `provider_probe_observations` (
                `observation_id` TEXT NOT NULL,
                `scan_id` TEXT,
                `key_record_id` TEXT NOT NULL,
                `provider_id` TEXT NOT NULL,
                `model_id` TEXT NOT NULL,
                `operation_kind` TEXT NOT NULL,
                `outcome` TEXT NOT NULL,
                `http_status` INTEGER,
                `error_kind` TEXT,
                `provider_code` TEXT,
                `served_model_id` TEXT,
                `latency_ms` INTEGER NOT NULL,
                `observed_at` INTEGER NOT NULL,
                PRIMARY KEY(`observation_id`),
                FOREIGN KEY(`scan_id`) REFERENCES `provider_scans`(`scan_id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`key_record_id`) REFERENCES `provider_keys`(`key_record_id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_probe_observations_scan_id` ON `provider_probe_observations` (`scan_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_probe_observations_key_record_id` ON `provider_probe_observations` (`key_record_id`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `provider_key_quotas` (
                `key_record_id` TEXT NOT NULL,
                `provider_id` TEXT NOT NULL,
                `scope` TEXT NOT NULL,
                `reset_kind` TEXT NOT NULL,
                `reset_at_epoch_ms` INTEGER,
                `retry_after_ms` INTEGER,
                `source` TEXT NOT NULL,
                `user_action_required` INTEGER NOT NULL,
                `error_kind` TEXT NOT NULL,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`key_record_id`),
                FOREIGN KEY(`key_record_id`) REFERENCES `provider_keys`(`key_record_id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `attachmentsJson` TEXT NOT NULL DEFAULT '[]'")
    }
}
