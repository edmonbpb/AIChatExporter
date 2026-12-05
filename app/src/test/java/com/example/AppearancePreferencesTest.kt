package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ui.theme.AppFontFamilyPreset
import com.example.ui.theme.AppTextColorPreset
import com.example.ui.theme.AppThemePreset
import com.example.ui.theme.AppearanceDefaults
import com.example.ui.theme.AppearancePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Round-trip and reset against a real [android.content.SharedPreferences] file, because the whole
 * point of these settings is that they survive a restart — and that «بازنشانی ظاهر» removes the
 * appearance keys without touching anything else in the same file.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppearancePreferencesTest {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var appearance: AppearancePreferences

    @Before
    fun setUp() {
        prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("appearance_prefs_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        appearance = AppearancePreferences(prefs)
    }

    @Test
    fun anEmptyFileAnswersTheObsidianDefaults() {
        val snapshot = appearance.load()
        assertEquals(AppThemePreset.OBSIDIAN, snapshot.themePreset)
        assertEquals(AppearanceDefaults.GLOBAL_TEXT_SCALE, snapshot.fontScale, 0.001f)
        assertEquals(AppearanceDefaults.FONT_FAMILY, snapshot.fontFamilyPreset)
        assertEquals(AppearanceDefaults.TEXT_COLOR, snapshot.textColorPreset)
        assertEquals(AppearanceDefaults.LOCAL_TEXT_SCALE, snapshot.navTextScale, 0.001f)
        assertEquals(AppearanceDefaults.LOCAL_TEXT_SCALE, snapshot.breadcrumbTextScale, 0.001f)
        assertFalse(snapshot.globalTextScaleCustomized)
        assertFalse(snapshot.globalFontFamilyCustomized)
        assertFalse(snapshot.globalTextColorCustomized)
    }

    @Test
    fun everyGlobalAndLocalValueSurvivesAReload() {
        appearance.saveThemePreset(AppThemePreset.PEARL_LIGHT)
        appearance.saveFontScale(1.15f)
        appearance.saveFontFamilyPreset(AppFontFamilyPreset.SERIF)
        appearance.saveTextColorPreset(AppTextColorPreset.SKY)
        appearance.saveNavTextScale(1.3f)
        appearance.saveNavFontFamilyPreset(AppFontFamilyPreset.MONOSPACE)
        appearance.saveBreadcrumbTextScale(1.5f)
        appearance.saveBreadcrumbFontFamilyPreset(AppFontFamilyPreset.SERIF)

        val snapshot = AppearancePreferences(prefs).load()
        assertEquals(AppThemePreset.PEARL_LIGHT, snapshot.themePreset)
        assertEquals(1.15f, snapshot.fontScale, 0.001f)
        assertEquals(AppFontFamilyPreset.SERIF, snapshot.fontFamilyPreset)
        assertEquals(AppTextColorPreset.SKY, snapshot.textColorPreset)
        assertEquals(1.3f, snapshot.navTextScale, 0.001f)
        assertEquals(AppFontFamilyPreset.MONOSPACE, snapshot.navFontFamilyPreset)
        assertEquals(1.5f, snapshot.breadcrumbTextScale, 0.001f)
        assertEquals(AppFontFamilyPreset.SERIF, snapshot.breadcrumbFontFamilyPreset)

        assertTrue(snapshot.globalTextScaleCustomized)
        assertTrue(snapshot.globalFontFamilyCustomized)
        assertTrue(snapshot.globalTextColorCustomized)
    }

    @Test
    fun pickingTheDefaultBackClearsTheCustomizedFlagButKeepsTheLocalValue() {
        appearance.saveNavTextScale(1.5f)
        appearance.saveFontScale(1.3f)
        assertTrue(appearance.load().globalTextScaleCustomized)

        appearance.saveFontScale(AppearanceDefaults.GLOBAL_TEXT_SCALE)

        val snapshot = appearance.load()
        assertFalse(snapshot.globalTextScaleCustomized)
        assertEquals(1.5f, snapshot.navTextScale, 0.001f)
    }

    @Test
    fun anInconsistentStoredFlagCannotPinADefaultValueOnTopOfTheLocalOne() {
        // A hand-edited or older file: flag says "customized", value is the default.
        prefs.edit()
            .putFloat(AppearancePreferences.KEY_FONT_SCALE, AppearanceDefaults.GLOBAL_TEXT_SCALE)
            .putBoolean(AppearancePreferences.KEY_GLOBAL_SCALE_CUSTOMIZED, true)
            .putFloat(AppearancePreferences.KEY_NAV_TEXT_SCALE, 1.5f)
            .commit()

        val snapshot = appearance.load()
        assertFalse(snapshot.globalTextScaleCustomized)
        assertEquals(1.5f, snapshot.navTextScale, 0.001f)
    }

    @Test
    fun outOfRangeAndUnknownStoredValuesAreRecoveredSafely() {
        prefs.edit()
            .putFloat(AppearancePreferences.KEY_FONT_SCALE, 99f)
            .putFloat(AppearancePreferences.KEY_NAV_TEXT_SCALE, -4f)
            .putString(AppearancePreferences.KEY_TEXT_COLOR, "not-a-colour")
            .putString(AppearancePreferences.KEY_NAV_FONT_FAMILY, "not-a-font")
            .commit()

        val snapshot = appearance.load()
        assertEquals(AppearanceDefaults.MAX_GLOBAL_TEXT_SCALE, snapshot.fontScale, 0.001f)
        assertEquals(AppearanceDefaults.MIN_LOCAL_TEXT_SCALE, snapshot.navTextScale, 0.001f)
        assertEquals(AppTextColorPreset.DEFAULT, snapshot.textColorPreset)
        assertEquals(AppFontFamilyPreset.VAZIRMATN, snapshot.navFontFamilyPreset)
    }

    @Test
    fun resetRemovesEveryAppearanceKeyAndNothingElse() {
        prefs.edit().putString("remembered_email", "keep@example.com").putBoolean("app_lock_enabled", true).commit()
        appearance.saveThemePreset(AppThemePreset.CRIMSON_ROSE)
        appearance.saveFontScale(1.3f)
        appearance.saveFontFamilyPreset(AppFontFamilyPreset.SERIF)
        appearance.saveTextColorPreset(AppTextColorPreset.GOLD)
        appearance.saveNavTextScale(1.5f)
        appearance.saveNavFontFamilyPreset(AppFontFamilyPreset.MONOSPACE)
        appearance.saveBreadcrumbTextScale(1.3f)
        appearance.saveBreadcrumbFontFamilyPreset(AppFontFamilyPreset.SERIF)

        appearance.resetAppearance()

        val snapshot = appearance.load()
        assertEquals(AppThemePreset.OBSIDIAN, snapshot.themePreset)
        assertEquals(AppearanceDefaults.GLOBAL_TEXT_SCALE, snapshot.fontScale, 0.001f)
        assertEquals(AppearanceDefaults.FONT_FAMILY, snapshot.fontFamilyPreset)
        assertEquals(AppearanceDefaults.TEXT_COLOR, snapshot.textColorPreset)
        assertEquals(AppearanceDefaults.LOCAL_TEXT_SCALE, snapshot.navTextScale, 0.001f)
        assertEquals(AppearanceDefaults.LOCAL_TEXT_SCALE, snapshot.breadcrumbTextScale, 0.001f)

        assertEquals("keep@example.com", prefs.getString("remembered_email", null))
        assertTrue(prefs.getBoolean("app_lock_enabled", false))
        assertNull(prefs.getString(AppearancePreferences.KEY_THEME, null))
        assertFalse(prefs.contains(AppearancePreferences.KEY_NAV_TEXT_SCALE))
        assertFalse(prefs.contains(AppearancePreferences.KEY_TEXT_COLOR))
    }
}
