package com.example

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AppFontFamilyPreset
import com.example.ui.theme.AppTextColorPreset
import com.example.ui.theme.AppThemePreset
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * The settings side of the appearance work: the new controls exist, the local navigation values are
 * saved per component, a customised global value visibly takes over the "effective" line, and the
 * reset button returns everything to the Obsidian defaults without touching other preferences.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class AppearanceSettingsUiTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var application: Application
    private lateinit var viewModel: MainViewModel

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        prefs().edit().clear().commit()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) {
            compose.runOnIdle { viewModel.viewModelScope.cancel() }
        }
        if (::application.isInitialized) {
            prefs().edit().clear().commit()
        }
    }

    @Test
    fun theNewAppearanceControlsAreOnTheScreen() {
        showSettings()

        scrollTo("text_color_default")
        compose.onNodeWithTag("text_color_default").assertExists()
        compose.onNodeWithTag("text_color_sky").assertExists()

        scrollTo("nav_local_scale_100")
        compose.onNodeWithTag("nav_local_scale_100").assertExists()
        compose.onNodeWithTag("nav_local_family_vazirmatn").assertExists()
        compose.onNodeWithTag("nav_effective_summary").assertExists()

        scrollTo("breadcrumb_local_scale_100")
        compose.onNodeWithTag("breadcrumb_local_scale_100").assertExists()
        compose.onNodeWithTag("breadcrumb_local_family_serif").assertExists()
        compose.onNodeWithTag("breadcrumb_effective_summary").assertExists()

        scrollTo("reset_appearance_btn")
        compose.onNodeWithTag("reset_appearance_btn").assertExists()
    }

    @Test
    fun theTwoNavigationComponentsKeepSeparateLocalValues() {
        showSettings()

        click("nav_local_scale_150")
        assertEquals(1.5f, viewModel.navTextScale.value, 0.001f)
        assertEquals(1.0f, viewModel.breadcrumbTextScale.value, 0.001f)

        click("breadcrumb_local_family_serif")
        assertEquals(AppFontFamilyPreset.SERIF, viewModel.breadcrumbFontFamilyPreset.value)
        assertEquals(AppFontFamilyPreset.VAZIRMATN, viewModel.navFontFamilyPreset.value)
    }

    @Test
    fun aCustomizedGlobalScaleVisiblyOverridesTheLocalValue() {
        showSettings()

        click("nav_local_scale_150")
        compose.onNodeWithTag("nav_effective_summary").assertTextContains("۱۵۰", substring = true)

        click("global_scale_115")

        assertTrue(viewModel.globalTextScaleCustomized.value)
        // The local value is still saved; it is simply not the one being drawn right now.
        assertEquals(1.5f, viewModel.navTextScale.value, 0.001f)
        compose.onNodeWithTag("nav_effective_summary").assertTextContains("۱۱۵", substring = true)
    }

    @Test
    fun resettingAppearanceReturnsTheThemeDefaultsAndKeepsOtherPreferences() {
        prefs().edit()
            .putString("remembered_email", "keep@example.com")
            .putString("theme_preset", AppThemePreset.PEARL_LIGHT.id)
            .putFloat("font_scale", 1.3f)
            .putString("font_family", AppFontFamilyPreset.SERIF.id)
            .putString("text_color_preset", AppTextColorPreset.SKY.id)
            .putFloat("nav_text_scale", 1.5f)
            .putString("nav_font_family", AppFontFamilyPreset.MONOSPACE.id)
            .putFloat("breadcrumb_text_scale", 1.3f)
            .putString("breadcrumb_font_family", AppFontFamilyPreset.SERIF.id)
            .commit()

        showSettings()

        click("reset_appearance_btn")
        compose.onNodeWithTag("reset_appearance_confirm").performClick()
        compose.waitForIdle()

        assertEquals(AppThemePreset.OBSIDIAN, viewModel.currentThemePreset.value)
        assertEquals(1.0f, viewModel.fontScale.value, 0.001f)
        assertEquals(AppFontFamilyPreset.VAZIRMATN, viewModel.fontFamilyPreset.value)
        assertEquals(AppTextColorPreset.DEFAULT, viewModel.textColorPreset.value)
        assertFalse(viewModel.globalTextScaleCustomized.value)
        assertEquals(1.0f, viewModel.navTextScale.value, 0.001f)
        assertEquals(1.0f, viewModel.breadcrumbTextScale.value, 0.001f)
        assertEquals(AppFontFamilyPreset.VAZIRMATN, viewModel.breadcrumbFontFamilyPreset.value)

        assertEquals("keep@example.com", prefs().getString("remembered_email", null))
        assertFalse(prefs().contains("nav_text_scale"))
    }

    private fun showSettings() {
        viewModel = MainViewModel(application)
        compose.setContent { MaterialTheme { SettingsScreen(viewModel) } }
        compose.waitForIdle()
    }

    private fun scrollTo(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo()
        compose.waitForIdle()
    }

    /** Scrolls the control into view and taps it, the way the other settings tests do. */
    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun prefs() = application.getSharedPreferences("aichat_auth_prefs", Context.MODE_PRIVATE)
}
