package com.example

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.ui.screens.SettingsScreen
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.util.ReflectionHelpers

/**
 * The shipped Settings screen with the default (cloud-disabled) flags: it offers local backup and
 * shows no account or Drive controls at all. The tags asserted absent are the ones the dormant tests
 * still exercise with the flags turned on, so their absence here is the shipped screen's promise.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class LocalOnlyUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var application: Application
    private lateinit var viewModel: MainViewModel

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        clearAccountState()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) {
            compose.runOnIdle { viewModel.viewModelScope.cancel() }
        }
        if (::application.isInitialized) {
            clearAccountState()
        }
    }

    @Test
    fun settingsShowsLocalBackupAndNoAccountOrDriveByDefault() {
        viewModel = MainViewModel(application)
        compose.setContent { MaterialTheme { SettingsScreen(viewModel) } }

        compose.onNodeWithTag("settings_screen").assertExists()
        compose.onNodeWithTag("local_backup_card").assertExists()
        compose.onNodeWithTag("local_backup_now").assertExists()
        compose.onNodeWithTag("local_restore").assertExists()
        compose.onNodeWithTag("local_backup_status").assertExists()

        compose.onNodeWithTag("user_profile_card").assertDoesNotExist()
        compose.onNodeWithTag("sign_in_google_btn").assertDoesNotExist()
        compose.onNodeWithTag("disconnect_btn").assertDoesNotExist()
        compose.onNodeWithTag("drive_connect_btn").assertDoesNotExist()
        compose.onNodeWithTag("drive_backup_now").assertDoesNotExist()
        compose.onNodeWithTag("drive_restore").assertDoesNotExist()
        compose.onNodeWithTag("drive_status").assertDoesNotExist()
        assertTrue(
            "the logout card must not exist when accounts are off",
            compose.onAllNodesWithText("خروج از حساب کاربری").fetchSemanticsNodes().isEmpty()
        )
    }

    /**
     * The preference files the screen reads, and the two process-wide Google caches dropped the same
     * way `SettingsHiddenTogglesTest` does it.
     */
    private fun clearAccountState() {
        listOf(SIGNIN_PREFS, DRIVE_BACKUP_PREFS, AUTH_PREFS).forEach { name ->
            application.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        resetGoogleAccountCache()
    }

    private fun resetGoogleAccountCache() {
        ReflectionHelpers.setStaticField(GOOGLE_ACCOUNT_HOLDER, GOOGLE_ACCOUNT_HOLDER_FIELD, null)
        ReflectionHelpers.setStaticField(GOOGLE_STORAGE, GOOGLE_STORAGE_FIELD, null)
    }

    private companion object {
        const val SIGNIN_PREFS = "com.google.android.gms.signin"
        const val DRIVE_BACKUP_PREFS = "drive_backup"
        const val AUTH_PREFS = "aichat_auth_prefs"

        val GOOGLE_ACCOUNT_HOLDER: Class<*> =
            com.google.android.gms.auth.api.signin.internal.zbn::class.java

        val GOOGLE_STORAGE: Class<*> =
            com.google.android.gms.auth.api.signin.internal.Storage::class.java

        const val GOOGLE_ACCOUNT_HOLDER_FIELD = "zbd"
        const val GOOGLE_STORAGE_FIELD = "zab"
    }
}
