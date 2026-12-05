package com.example

import com.example.ui.theme.AppFontFamilyPreset
import com.example.ui.theme.AppTextColorPreset
import com.example.ui.theme.AppearanceDefaults
import com.example.ui.theme.effectiveFontFamily
import com.example.ui.theme.effectiveTextScale
import com.example.ui.theme.fontFamilyIsCustomized
import com.example.ui.theme.scaleIsCustomized
import com.example.ui.theme.textColorIsCustomized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The precedence rule the settings screen promises in words: a global feature the user explicitly
 * customised wins over the navigation component's own value, and an untouched global default lets
 * that local value through unchanged.
 */
class AppearancePrecedenceTest {

    @Test
    fun anUntouchedGlobalScaleLetsTheLocalValueThrough() {
        assertEquals(1.5f, effectiveTextScale(1.0f, false, 1.5f), 0.001f)
    }

    @Test
    fun aCustomizedGlobalScaleWinsOverTheLocalValue() {
        assertEquals(1.15f, effectiveTextScale(1.15f, true, 1.5f), 0.001f)
    }

    @Test
    fun anUntouchedGlobalFamilyLetsTheLocalFamilyThrough() {
        assertEquals(
            AppFontFamilyPreset.MONOSPACE,
            effectiveFontFamily(AppFontFamilyPreset.VAZIRMATN, false, AppFontFamilyPreset.MONOSPACE)
        )
    }

    @Test
    fun aCustomizedGlobalFamilyWinsOverTheLocalFamily() {
        assertEquals(
            AppFontFamilyPreset.SERIF,
            effectiveFontFamily(AppFontFamilyPreset.SERIF, true, AppFontFamilyPreset.MONOSPACE)
        )
    }

    @Test
    fun onlyAValueThatDiffersFromTheDefaultCountsAsCustomized() {
        assertFalse(scaleIsCustomized(AppearanceDefaults.GLOBAL_TEXT_SCALE))
        assertTrue(scaleIsCustomized(1.15f))

        assertFalse(fontFamilyIsCustomized(AppearanceDefaults.FONT_FAMILY))
        assertTrue(fontFamilyIsCustomized(AppFontFamilyPreset.SERIF))

        assertFalse(textColorIsCustomized(AppearanceDefaults.TEXT_COLOR))
        assertTrue(textColorIsCustomized(AppTextColorPreset.SKY))
    }

    @Test
    fun localScalesAreClampedIntoTheirRange() {
        assertEquals(AppearanceDefaults.MIN_LOCAL_TEXT_SCALE, AppearanceDefaults.clampLocalScale(0.1f), 0.001f)
        assertEquals(AppearanceDefaults.MAX_LOCAL_TEXT_SCALE, AppearanceDefaults.clampLocalScale(9f), 0.001f)
        assertEquals(AppearanceDefaults.LOCAL_TEXT_SCALE, AppearanceDefaults.clampLocalScale(Float.NaN), 0.001f)
        assertEquals(1.3f, AppearanceDefaults.clampLocalScale(1.3f), 0.001f)
    }

    @Test
    fun globalScalesAreClampedIntoTheTypographyRange() {
        assertEquals(AppearanceDefaults.MIN_GLOBAL_TEXT_SCALE, AppearanceDefaults.clampGlobalScale(0.1f), 0.001f)
        assertEquals(AppearanceDefaults.MAX_GLOBAL_TEXT_SCALE, AppearanceDefaults.clampGlobalScale(9f), 0.001f)
        assertEquals(AppearanceDefaults.GLOBAL_TEXT_SCALE, AppearanceDefaults.clampGlobalScale(Float.NaN), 0.001f)
    }

    @Test
    fun theDefaultColourLeavesTheThemeRoleAloneAndEveryOtherPresetHasBothVariants() {
        assertNull(AppTextColorPreset.DEFAULT.textColorOrNull(isDark = true))
        assertNull(AppTextColorPreset.DEFAULT.textColorOrNull(isDark = false))

        AppTextColorPreset.values().filter { it != AppTextColorPreset.DEFAULT }.forEach { preset ->
            assertNotNull("${preset.id} needs a dark variant", preset.textColorOrNull(isDark = true))
            assertNotNull("${preset.id} needs a light variant", preset.textColorOrNull(isDark = false))
        }
    }

    @Test
    fun unknownPersistedIdsFallBackToTheSafeDefaults() {
        assertEquals(AppTextColorPreset.DEFAULT, AppTextColorPreset.fromId("no-such-colour"))
        assertEquals(AppTextColorPreset.DEFAULT, AppTextColorPreset.fromId(null))
        assertEquals(AppFontFamilyPreset.VAZIRMATN, AppFontFamilyPreset.fromId("no-such-font"))
        assertEquals(AppTextColorPreset.SKY, AppTextColorPreset.fromId("sky"))
    }
}
