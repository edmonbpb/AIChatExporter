package com.example.ui.theme

import android.content.SharedPreferences
import kotlin.math.abs

/**
 * The one place that decides what "default appearance" means, so the settings screen, the view
 * model and the reset button cannot drift apart.
 */
object AppearanceDefaults {
    const val GLOBAL_TEXT_SCALE = 1f
    const val LOCAL_TEXT_SCALE = 1f

    /** The local navigation sliders may go a little wider than the global scale on purpose. */
    const val MIN_LOCAL_TEXT_SCALE = 0.8f
    const val MAX_LOCAL_TEXT_SCALE = 1.6f

    /** Matches the clamp inside [createScaledTypography], so a stored value is never silently cut. */
    const val MIN_GLOBAL_TEXT_SCALE = 0.75f
    const val MAX_GLOBAL_TEXT_SCALE = 1.4f

    val FONT_FAMILY = AppFontFamilyPreset.VAZIRMATN
    val TEXT_COLOR = AppTextColorPreset.DEFAULT
    val THEME = AppThemePreset.OBSIDIAN

    fun clampLocalScale(value: Float): Float =
        if (value.isFinite()) value.coerceIn(MIN_LOCAL_TEXT_SCALE, MAX_LOCAL_TEXT_SCALE) else LOCAL_TEXT_SCALE

    fun clampGlobalScale(value: Float): Float =
        if (value.isFinite()) value.coerceIn(MIN_GLOBAL_TEXT_SCALE, MAX_GLOBAL_TEXT_SCALE) else GLOBAL_TEXT_SCALE
}

/**
 * A global appearance value only outranks the navigation bar's own saved value once the user has
 * explicitly picked something other than the theme default. Picking the default back is therefore
 * the documented way to hand control back to the local value without wiping it.
 */
fun effectiveTextScale(globalScale: Float, globalCustomized: Boolean, localScale: Float): Float =
    if (globalCustomized) globalScale else localScale

fun effectiveFontFamily(
    globalFamily: AppFontFamilyPreset,
    globalCustomized: Boolean,
    localFamily: AppFontFamilyPreset
): AppFontFamilyPreset = if (globalCustomized) globalFamily else localFamily

fun scaleIsCustomized(scale: Float): Boolean =
    abs(scale - AppearanceDefaults.GLOBAL_TEXT_SCALE) > 0.001f

fun fontFamilyIsCustomized(preset: AppFontFamilyPreset): Boolean =
    preset != AppearanceDefaults.FONT_FAMILY

fun textColorIsCustomized(preset: AppTextColorPreset): Boolean =
    preset != AppearanceDefaults.TEXT_COLOR

/**
 * Reads and writes every appearance key in `aichat_auth_prefs`. Kept out of the view model so the
 * round-trip and the reset can be exercised against a real [SharedPreferences] on the JVM.
 *
 * Only appearance keys are touched here: the account, the API keys and the workflow flags live in
 * the same file and must survive a reset untouched.
 */
class AppearancePreferences(private val prefs: SharedPreferences) {

    data class Snapshot(
        val themePreset: AppThemePreset = AppearanceDefaults.THEME,
        val fontScale: Float = AppearanceDefaults.GLOBAL_TEXT_SCALE,
        val fontFamilyPreset: AppFontFamilyPreset = AppearanceDefaults.FONT_FAMILY,
        val textColorPreset: AppTextColorPreset = AppearanceDefaults.TEXT_COLOR,
        val globalTextScaleCustomized: Boolean = false,
        val globalFontFamilyCustomized: Boolean = false,
        val globalTextColorCustomized: Boolean = false,
        val navTextScale: Float = AppearanceDefaults.LOCAL_TEXT_SCALE,
        val navFontFamilyPreset: AppFontFamilyPreset = AppearanceDefaults.FONT_FAMILY,
        val breadcrumbTextScale: Float = AppearanceDefaults.LOCAL_TEXT_SCALE,
        val breadcrumbFontFamilyPreset: AppFontFamilyPreset = AppearanceDefaults.FONT_FAMILY
    )

    fun load(): Snapshot {
        val fontScale = AppearanceDefaults.clampGlobalScale(
            prefs.getFloat(KEY_FONT_SCALE, AppearanceDefaults.GLOBAL_TEXT_SCALE)
        )
        val fontFamily = AppFontFamilyPreset.fromId(prefs.getString(KEY_FONT_FAMILY, null))
        val textColor = AppTextColorPreset.fromId(prefs.getString(KEY_TEXT_COLOR, null))
        return Snapshot(
            themePreset = AppThemePreset.fromId(
                prefs.getString(KEY_THEME, null) ?: AppearanceDefaults.THEME.id
            ),
            fontScale = fontScale,
            fontFamilyPreset = fontFamily,
            textColorPreset = textColor,
            // A stored flag is only honoured while the value really differs from the default: an
            // old or hand-edited file can never pin a default value on top of the local setting.
            globalTextScaleCustomized = prefs.getBoolean(KEY_GLOBAL_SCALE_CUSTOMIZED, false) &&
                scaleIsCustomized(fontScale),
            globalFontFamilyCustomized = prefs.getBoolean(KEY_GLOBAL_FAMILY_CUSTOMIZED, false) &&
                fontFamilyIsCustomized(fontFamily),
            globalTextColorCustomized = prefs.getBoolean(KEY_GLOBAL_COLOR_CUSTOMIZED, false) &&
                textColorIsCustomized(textColor),
            navTextScale = AppearanceDefaults.clampLocalScale(
                prefs.getFloat(KEY_NAV_TEXT_SCALE, AppearanceDefaults.LOCAL_TEXT_SCALE)
            ),
            navFontFamilyPreset = AppFontFamilyPreset.fromId(prefs.getString(KEY_NAV_FONT_FAMILY, null)),
            breadcrumbTextScale = AppearanceDefaults.clampLocalScale(
                prefs.getFloat(KEY_BREADCRUMB_TEXT_SCALE, AppearanceDefaults.LOCAL_TEXT_SCALE)
            ),
            breadcrumbFontFamilyPreset = AppFontFamilyPreset.fromId(
                prefs.getString(KEY_BREADCRUMB_FONT_FAMILY, null)
            )
        )
    }

    fun saveThemePreset(preset: AppThemePreset) {
        prefs.edit().putString(KEY_THEME, preset.id).apply()
    }

    fun saveFontScale(scale: Float) {
        val clamped = AppearanceDefaults.clampGlobalScale(scale)
        prefs.edit()
            .putFloat(KEY_FONT_SCALE, clamped)
            .putBoolean(KEY_GLOBAL_SCALE_CUSTOMIZED, scaleIsCustomized(clamped))
            .apply()
    }

    fun saveFontFamilyPreset(preset: AppFontFamilyPreset) {
        prefs.edit()
            .putString(KEY_FONT_FAMILY, preset.id)
            .putBoolean(KEY_GLOBAL_FAMILY_CUSTOMIZED, fontFamilyIsCustomized(preset))
            .apply()
    }

    fun saveTextColorPreset(preset: AppTextColorPreset) {
        prefs.edit()
            .putString(KEY_TEXT_COLOR, preset.id)
            .putBoolean(KEY_GLOBAL_COLOR_CUSTOMIZED, textColorIsCustomized(preset))
            .apply()
    }

    fun saveNavTextScale(scale: Float) {
        prefs.edit().putFloat(KEY_NAV_TEXT_SCALE, AppearanceDefaults.clampLocalScale(scale)).apply()
    }

    fun saveNavFontFamilyPreset(preset: AppFontFamilyPreset) {
        prefs.edit().putString(KEY_NAV_FONT_FAMILY, preset.id).apply()
    }

    fun saveBreadcrumbTextScale(scale: Float) {
        prefs.edit()
            .putFloat(KEY_BREADCRUMB_TEXT_SCALE, AppearanceDefaults.clampLocalScale(scale))
            .apply()
    }

    fun saveBreadcrumbFontFamilyPreset(preset: AppFontFamilyPreset) {
        prefs.edit().putString(KEY_BREADCRUMB_FONT_FAMILY, preset.id).apply()
    }

    /**
     * «بازنشانی ظاهر»: drops every appearance key, so the next [load] answers the Obsidian theme and
     * the defaults for scale, family and colour. Nothing else in the file is removed.
     */
    fun resetAppearance() {
        prefs.edit().apply {
            remove(KEY_THEME)
            remove(KEY_FONT_SCALE)
            remove(KEY_FONT_FAMILY)
            remove(KEY_TEXT_COLOR)
            remove(KEY_GLOBAL_SCALE_CUSTOMIZED)
            remove(KEY_GLOBAL_FAMILY_CUSTOMIZED)
            remove(KEY_GLOBAL_COLOR_CUSTOMIZED)
            remove(KEY_NAV_TEXT_SCALE)
            remove(KEY_NAV_FONT_FAMILY)
            remove(KEY_BREADCRUMB_TEXT_SCALE)
            remove(KEY_BREADCRUMB_FONT_FAMILY)
        }.apply()
    }

    companion object {
        // The first three names predate this class and are kept verbatim so existing installs keep
        // their chosen theme and scale.
        const val KEY_THEME = "theme_preset"
        const val KEY_FONT_SCALE = "font_scale"
        const val KEY_FONT_FAMILY = "font_family"
        const val KEY_TEXT_COLOR = "text_color_preset"
        const val KEY_GLOBAL_SCALE_CUSTOMIZED = "global_text_scale_customized"
        const val KEY_GLOBAL_FAMILY_CUSTOMIZED = "global_font_family_customized"
        const val KEY_GLOBAL_COLOR_CUSTOMIZED = "global_text_color_customized"
        const val KEY_NAV_TEXT_SCALE = "nav_text_scale"
        const val KEY_NAV_FONT_FAMILY = "nav_font_family"
        const val KEY_BREADCRUMB_TEXT_SCALE = "breadcrumb_text_scale"
        const val KEY_BREADCRUMB_FONT_FAMILY = "breadcrumb_font_family"
    }
}
