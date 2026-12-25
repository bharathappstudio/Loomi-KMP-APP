package com.echo.loomi.ui.theme

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color

/** Every theme the user can pick from the "Theme" bottom sheet in Settings. */
enum class ThemePresetId {
    DEFAULT_DYNAMIC,
    SAGE_GREEN,
    SUNSET_ORANGE,
    PURPLE_PINK,
    OCEAN_BLUE,
    SUNNY_YELLOW,
    DARK_GREY
}

/** Static metadata used to draw one row in the theme picker: title, subtitle, and the 4 preview dots. */
data class ThemePresetInfo(
    val id: ThemePresetId,
    val title: String,
    val subtitle: String,
    val swatches: List<Color> // always 4 colors, left to right
)

val ThemePresets: List<ThemePresetInfo> = listOf(
    ThemePresetInfo(
        id = ThemePresetId.DEFAULT_DYNAMIC,
        title = "Default (Dynamic)",
        subtitle = "System wallpaper colors",
        swatches = listOf(
            Color(0xFF4A4458),
            Color(0xFF5C5564),
            Color(0xFF8C6B74),
            Color(0xFFE8DEF8)
        )
    ),
    ThemePresetInfo(
        id = ThemePresetId.SAGE_GREEN,
        title = "Sage Green",
        subtitle = "Soft mint and sage tones",
        swatches = listOf(
            Color(0xFF2E7D54),
            Color(0xFF8ECAE6),
            Color(0xFFBFE3C8),
            Color(0xFF000000)
        )
    ),
    ThemePresetInfo(
        id = ThemePresetId.SUNSET_ORANGE,
        title = "Sunset Orange",
        subtitle = "Warm amber and peach tones",
        swatches = listOf(
            Color(0xFFB8591E),
            Color(0xFFF3BC9A),
            Color(0xFFE0B465),
            Color(0xFF000000)
        )
    ),
    ThemePresetInfo(
        id = ThemePresetId.PURPLE_PINK,
        title = "Purple Pink",
        subtitle = "Soft orchid and blush pink",
        swatches = listOf(
            Color(0xFF8E2DA8),
            Color(0xFFEFA8E0),
            Color(0xFFF08FA0),
            Color(0xFF000000)
        )
    ),
    ThemePresetInfo(
        id = ThemePresetId.OCEAN_BLUE,
        title = "Ocean Blue",
        subtitle = "Calm ocean and sky tones",
        swatches = listOf(
            Color(0xFF0F6FA8),
            Color(0xFFA7CDEE),
            Color(0xFFB8AEE8),
            Color(0xFF000000)
        )
    ),
    ThemePresetInfo(
        id = ThemePresetId.SUNNY_YELLOW,
        title = "Sunny Yellow",
        subtitle = "Warm honey and gold tones",
        swatches = listOf(
            Color(0xFF6B5B00),
            Color(0xFFFCD34D),
            Color(0xFFA8D8B9),
            Color(0xFF000000)
        )
    ),
    ThemePresetInfo(
        id = ThemePresetId.DARK_GREY,
        title = "Dark & Grey",
        subtitle = "Monochrome and gray tones",
        swatches = listOf(
            Color(0xFF1A1A1A),
            Color(0xFFBDBDBD),
            Color(0xFFE0E0E0),
            Color(0xFF000000)
        )
    )
)

fun themePresetInfo(id: ThemePresetId): ThemePresetInfo =
    ThemePresets.first { it.id == id }

// --- Material3 color schemes for the fixed presets --------------------------
// (DEFAULT_DYNAMIC doesn't need one here — LoomiTheme resolves it to the
// system dynamic colors, or the original purple scheme as a pre-S fallback.)

private fun presetLightScheme(primary: Color, secondary: Color, tertiary: Color): ColorScheme =
    lightColorScheme(
        primary = primary,
        secondary = secondary,
        tertiary = tertiary,
        background = Color.White,
        surface = Color.White,
        onBackground = Color.Black,
        onSurface = Color.Black,
        surfaceVariant = Color(0xFFF5F5F5),
        onSurfaceVariant = Color.Gray
    )

private fun presetDarkScheme(primary: Color, secondary: Color, tertiary: Color): ColorScheme =
    darkColorScheme(
        primary = primary,
        secondary = secondary,
        tertiary = tertiary,
        background = Color(0xFF000000),
        surface = Color(0xFF000000),
        onBackground = Color(0xFFFFFFFF),
        onSurface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFF121212),
        onSurfaceVariant = Color(0xFFEEEEEE)
    )

private val presetLightSchemes: Map<ThemePresetId, ColorScheme> = mapOf(
    ThemePresetId.SAGE_GREEN to presetLightScheme(Color(0xFF2E7D54), Color(0xFF4F6354), Color(0xFF3B6E8C)),
    ThemePresetId.SUNSET_ORANGE to presetLightScheme(Color(0xFFB8591E), Color(0xFF8A5A3B), Color(0xFFBF8F3F)),
    ThemePresetId.PURPLE_PINK to presetLightScheme(Color(0xFF8E2DA8), Color(0xFF80508C), Color(0xFFD0608C)),
    ThemePresetId.OCEAN_BLUE to presetLightScheme(Color(0xFF0F6FA8), Color(0xFF4C6B8A), Color(0xFF6E63B0)),
    ThemePresetId.SUNNY_YELLOW to presetLightScheme(Color(0xFF6B5B00), Color(0xFF7A6B2E), Color(0xFF4F7A5E)),
    ThemePresetId.DARK_GREY to presetLightScheme(Color(0xFF424242), Color(0xFF5C5C5C), Color(0xFF757575))
)

private val presetDarkSchemes: Map<ThemePresetId, ColorScheme> = mapOf(
    ThemePresetId.SAGE_GREEN to presetDarkScheme(Color(0xFF8ECAA8), Color(0xFFB3CCB9), Color(0xFF9FCBE0)),
    ThemePresetId.SUNSET_ORANGE to presetDarkScheme(Color(0xFFF3A86A), Color(0xFFE3C2A8), Color(0xFFE6C878)),
    ThemePresetId.PURPLE_PINK to presetDarkScheme(Color(0xFFE3A8F0), Color(0xFFD9BEDE), Color(0xFFF2A8C2)),
    ThemePresetId.OCEAN_BLUE to presetDarkScheme(Color(0xFF8CC8F0), Color(0xFFB8CCE0), Color(0xFFC2B8EE)),
    ThemePresetId.SUNNY_YELLOW to presetDarkScheme(Color(0xFFFCD34D), Color(0xFFE6D48A), Color(0xFFA8D8B9)),
    ThemePresetId.DARK_GREY to presetDarkScheme(Color(0xFFD6D6D6), Color(0xFFBDBDBD), Color(0xFF9E9E9E))
)

/** Null for DEFAULT_DYNAMIC — caller falls back to dynamic/purple colors for that one. */
fun fixedPresetColorScheme(id: ThemePresetId, isDark: Boolean): ColorScheme? {
    return if (isDark) presetDarkSchemes[id] else presetLightSchemes[id]
}

// --- Persisted selection -----------------------------------------------------

private const val THEME_PREFS_NAME = "echo_prefs"
private const val THEME_PREF_KEY = "theme_preset"

/**
 * In-memory selection, read by [LoomiTheme] on every recomposition. Saving a new
 * preset updates this immediately, so the whole app re-themes live with no
 * activity restart needed.
 */
val selectedThemePreset = mutableStateOf(ThemePresetId.DEFAULT_DYNAMIC)

fun loadSavedThemePreset(context: Context): ThemePresetId {
    val prefs = context.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
    val saved = prefs.getString(THEME_PREF_KEY, ThemePresetId.DEFAULT_DYNAMIC.name)
    return runCatching { ThemePresetId.valueOf(saved ?: "") }
        .getOrDefault(ThemePresetId.DEFAULT_DYNAMIC)
}

fun saveThemePreset(context: Context, id: ThemePresetId) {
    context.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(THEME_PREF_KEY, id.name)
        .apply()
    selectedThemePreset.value = id
}
