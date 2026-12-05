package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

enum class AppThemePreset(
    val id: String,
    val titleFa: String,
    val previewPrimary: Color,
    val previewSecondary: Color,
    val previewBg: Color,
    val isDark: Boolean = true
) {
    OBSIDIAN("obsidian", "آبسیدین نئون (پیش‌فرض)", Color(0xFF6366F1), Color(0xFF06B6D4), Color(0xFF090D16), true),
    MIDNIGHT_NAVY("midnight_navy", "سرمه‌ای کهکشانی", Color(0xFF3B82F6), Color(0xFFF59E0B), Color(0xFF0A1128), true),
    CYBERPUNK_EMERALD("cyberpunk_emerald", "زمردی ماتریکس", Color(0xFF10B981), Color(0xFF14B8A6), Color(0xFF08140E), true),
    CRIMSON_ROSE("crimson_rose", "یاقوتی و زرشکی", Color(0xFFE11D48), Color(0xFFA855F7), Color(0xFF170A12), true),
    PEARL_LIGHT("pearl_light", "مرواریدی روز (روشن)", Color(0xFF4338CA), Color(0xFF0D9488), Color(0xFFF8FAFC), false);

    companion object {
        fun fromId(id: String?): AppThemePreset = values().firstOrNull { it.id == id } ?: OBSIDIAN
    }
}

/**
 * A closed palette for the base colour of ordinary interface text and conversation messages.
 *
 * It is deliberately not a colour picker: every entry carries a readable variant for a dark theme
 * and one for a light theme, so the user cannot paint body text in a colour that disappears into
 * the background. [DEFAULT] means "leave the theme's own text role alone".
 *
 * Semantic colours are never taken from here: error, warning, success, links, selection and the
 * navigation state colours keep their own values.
 */
enum class AppTextColorPreset(
    val id: String,
    val titleFa: String,
    private val darkArgb: Long?,
    private val lightArgb: Long?
) {
    DEFAULT("default", "پیش‌فرض تم", null, null),
    SNOW("snow", "سفید برفی", 0xFFF8FAFC, 0xFF0F172A),
    IVORY("ivory", "شیری گرم", 0xFFFDF6E3, 0xFF3B3226),
    MINT("mint", "نعنایی", 0xFFA7F3D0, 0xFF065F46),
    SKY("sky", "آبی آسمانی", 0xFFBAE6FD, 0xFF0C4A6E),
    ROSE("rose", "گلبهی", 0xFFFECDD3, 0xFF881337),
    GOLD("gold", "طلایی", 0xFFFDE68A, 0xFF713F12);

    /** The text colour for this preset, or null when the theme's own role must be kept. */
    fun textColorOrNull(isDark: Boolean): Color? =
        (if (isDark) darkArgb else lightArgb)?.let { Color(it) }

    /** The dot drawn in the settings palette; [DEFAULT] shows the theme's normal text colour. */
    fun swatch(isDark: Boolean): Color =
        textColorOrNull(isDark) ?: if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)

    companion object {
        fun fromId(id: String?): AppTextColorPreset = values().firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * The base colour chosen for ordinary text, or [Color.Unspecified] while the user has not
 * customised it. Text composables that would otherwise fall back to a hardcoded colour read this.
 */
val LocalAppTextColor = staticCompositionLocalOf { Color.Unspecified }

/** The base colour ordinary text should use right now: the user's choice, else the theme's role. */
@Composable
fun appBaseTextColor(): Color {
    val custom = LocalAppTextColor.current
    return if (custom.isSpecified) custom else MaterialTheme.colorScheme.onSurface
}

enum class AppFontFamilyPreset(val id: String, val titleFa: String, val fontFamily: FontFamily) {
    VAZIRMATN("vazirmatn", "وزیرمتن (مدرن)", FontFamily(
            Font(R.font.vazirmatn_regular, FontWeight.Normal),
            Font(R.font.vazirmatn_medium, FontWeight.Medium),
            Font(R.font.vazirmatn_bold, FontWeight.Bold)
        )
    ),
    SERIF("serif", "نسخ و رسمی (سریف)", FontFamily.Serif),
    MONOSPACE("monospace", "یکدست و فنی (مونو)", FontFamily.Monospace);

    companion object {
        fun fromId(id: String?): AppFontFamilyPreset = values().firstOrNull { it.id == id } ?: VAZIRMATN
    }
}

private val ObsidianColorScheme = darkColorScheme(
    primary = Color(0xFF6366F1),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E1B4B),
    onPrimaryContainer = Color(0xFFA5B4FC),
    secondary = Color(0xFF06B6D4),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF083344),
    onSecondaryContainer = Color(0xFF67E8F9),
    tertiary = Color(0xFFF59E0B),
    onTertiary = Color.Black,
    background = Color(0xFF090D16),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF111827),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF1E293B)
)

private val MidnightNavyColorScheme = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFF93C5FD),
    secondary = Color(0xFFF59E0B),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF451A03),
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = Color(0xFF06B6D4),
    onTertiary = Color.Black,
    background = Color(0xFF0A1128),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF101F42),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E2D5A),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF2E4374),
    outlineVariant = Color(0xFF1A294A)
)

private val CyberpunkEmeraldColorScheme = darkColorScheme(
    primary = Color(0xFF10B981),
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF064E3B),
    onPrimaryContainer = Color(0xFF6EE7B7),
    secondary = Color(0xFF14B8A6),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF134E4A),
    onSecondaryContainer = Color(0xFF5EEAD4),
    tertiary = Color(0xFF34D399),
    onTertiary = Color.Black,
    background = Color(0xFF08140E),
    onBackground = Color(0xFFECFDF5),
    surface = Color(0xFF0F241C),
    onSurface = Color(0xFFECFDF5),
    surfaceVariant = Color(0xFF16382C),
    onSurfaceVariant = Color(0xFF86EFAC),
    outline = Color(0xFF1F4E3C),
    outlineVariant = Color(0xFF0F2E22)
)

private val CrimsonRoseColorScheme = darkColorScheme(
    primary = Color(0xFFE11D48),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4C0519),
    onPrimaryContainer = Color(0xFFFDA4AF),
    secondary = Color(0xFFA855F7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF3B0764),
    onSecondaryContainer = Color(0xFFD8B4FE),
    tertiary = Color(0xFFFB7185),
    onTertiary = Color.Black,
    background = Color(0xFF170A12),
    onBackground = Color(0xFFFFF1F2),
    surface = Color(0xFF26101E),
    onSurface = Color(0xFFFFF1F2),
    surfaceVariant = Color(0xFF3B1830),
    onSurfaceVariant = Color(0xFFFDA4AF),
    outline = Color(0xFF5C2346),
    outlineVariant = Color(0xFF2D1223)
)

private val PearlLightColorScheme = lightColorScheme(
    primary = Color(0xFF4338CA),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEEF2FF),
    onPrimaryContainer = Color(0xFF312E81),
    secondary = Color(0xFF0D9488),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF115E59),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0)
)

/**
 * Builds the Material3 type scale from the chosen font and scale.
 *
 * The base text colour is deliberately NOT baked into these styles: a style colour outranks the
 * content colour a button or badge provides, which would repaint every button label. The colour is
 * applied to the `onSurface` / `onBackground` / `onSurfaceVariant` roles instead, so ordinary text
 * follows it while anything with its own colour keeps it.
 */
fun createScaledTypography(
    fontScale: Float,
    fontFamily: FontFamily
): Typography {
    val scale = fontScale.coerceIn(0.75f, 1.4f)

    fun style(size: Int, lineHeight: Int, weight: FontWeight) = TextStyle(
        fontFamily = fontFamily,
        fontWeight = weight,
        fontSize = (size * scale).sp,
        lineHeight = (lineHeight * scale).sp
    )

    return Typography(
        displayLarge = style(32, 40, FontWeight.Bold),
        displayMedium = style(28, 36, FontWeight.Normal),
        displaySmall = style(24, 32, FontWeight.Normal),
        headlineLarge = style(32, 40, FontWeight.Normal),
        headlineMedium = style(24, 32, FontWeight.SemiBold),
        headlineSmall = style(24, 32, FontWeight.Normal),
        titleLarge = style(20, 28, FontWeight.Bold),
        titleMedium = style(16, 24, FontWeight.SemiBold),
        titleSmall = style(14, 20, FontWeight.Medium),
        bodyLarge = style(15, 24, FontWeight.Normal),
        bodyMedium = style(14, 20, FontWeight.Normal),
        bodySmall = style(12, 16, FontWeight.Normal),
        labelLarge = style(14, 20, FontWeight.Medium),
        labelMedium = style(12, 16, FontWeight.Medium),
        labelSmall = style(10, 14, FontWeight.Normal)
    )
}

@Composable
fun AIChatExporterTheme(
    themePreset: AppThemePreset = AppThemePreset.OBSIDIAN,
    fontScale: Float = 1.0f,
    fontFamilyPreset: AppFontFamilyPreset = AppFontFamilyPreset.VAZIRMATN,
    textColorPreset: AppTextColorPreset = AppTextColorPreset.DEFAULT,
    textColorCustomized: Boolean = false,
    content: @Composable () -> Unit
) {
    val baseColorScheme = when (themePreset) {
        AppThemePreset.OBSIDIAN -> ObsidianColorScheme
        AppThemePreset.MIDNIGHT_NAVY -> MidnightNavyColorScheme
        AppThemePreset.CYBERPUNK_EMERALD -> CyberpunkEmeraldColorScheme
        AppThemePreset.CRIMSON_ROSE -> CrimsonRoseColorScheme
        AppThemePreset.PEARL_LIGHT -> PearlLightColorScheme
    }

    // Only the ordinary text roles move. error, primary/secondary/tertiary, outline and the
    // navigation state colours keep the theme's own values, so nothing functional loses its meaning.
    val baseTextColor = if (textColorCustomized) textColorPreset.textColorOrNull(themePreset.isDark) else null
    val colorScheme = if (baseTextColor == null) {
        baseColorScheme
    } else {
        baseColorScheme.copy(
            onSurface = baseTextColor,
            onBackground = baseTextColor,
            onSurfaceVariant = baseTextColor
        )
    }

    val dynamicTypography = createScaledTypography(
        fontScale = fontScale,
        fontFamily = fontFamilyPreset.fontFamily
    )

    CompositionLocalProvider(LocalAppTextColor provides (baseTextColor ?: Color.Unspecified)) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = dynamicTypography,
            content = content
        )
    }
}
