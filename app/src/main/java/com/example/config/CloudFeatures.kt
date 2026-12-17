package com.example.config

/**
 * Temporary master switches for cloud features. Both are false for this release: the app is
 * local-only and needs no Firebase project or Drive consent. Flip to true after restoring the
 * Firebase build wiring and Drive entry points to re-enable cloud features.
 */
object CloudFeatures {
    const val ACCOUNT_ENABLED = false
    const val DRIVE_BACKUP_ENABLED = false
}