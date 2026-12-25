package com.echo.loomi.ui.theme

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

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

// Every preset colors the whole app: background, cards, sheets, buttons and text.
private fun presetLightScheme(primary: Color, container: Color, tertiary: Color, background: Color): ColorScheme {
    fun tone(amount: Float) = lerp(background, primary, amount)
    val text = Color(0xFF1A1C1A)
    val onContainer = lerp(primary, Color.Black, 0.65f)
    return lightColorScheme(
        primary = primary, onPrimary = Color.White,
        primaryContainer = container, onPrimaryContainer = onContainer,
        secondary = lerp(primary, Color.Gray, 0.35f), onSecondary = Color.White,
        secondaryContainer = container, onSecondaryContainer = onContainer,
        tertiary = tertiary, onTertiary = Color.White,
        background = background, onBackground = text,
        surface = background, onSurface = text,
        surfaceVariant = tone(0.10f), onSurfaceVariant = Color(0xFF4A4D4B),
        surfaceContainerLowest = Color.White, surfaceContainerLow = tone(0.04f),
        surfaceContainer = tone(0.06f), surfaceContainerHigh = tone(0.08f),
        surfaceContainerHighest = tone(0.11f),
        outline = tone(0.45f), outlineVariant = tone(0.20f), surfaceTint = primary
    )
}

private fun presetDarkScheme(primary: Color, container: Color, tertiary: Color, background: Color): ColorScheme {
    val bright = lerp(primary, Color.White, 0.55f)
    val text = Color(0xFFE5E5E7)
    fun tone(amount: Float) = lerp(background, bright, amount)
    return darkColorScheme(
        primary = bright, onPrimary = background,
        primaryContainer = lerp(primary, background, 0.35f), onPrimaryContainer = container,
        secondary = lerp(bright, Color.Gray, 0.35f), onSecondary = background,
        secondaryContainer = lerp(primary, background, 0.45f), onSecondaryContainer = container,
        tertiary = lerp(tertiary, Color.White, 0.45f), onTertiary = background,
        background = background, onBackground = text,
        surface = background, onSurface = text,
        surfaceVariant = tone(0.14f), onSurfaceVariant = Color(0xFFC4C6C5),
        surfaceContainerLowest = background, surfaceContainerLow = tone(0.04f),
        surfaceContainer = tone(0.07f), surfaceContainerHigh = tone(0.10f),
        surfaceContainerHighest = tone(0.14f),
        outline = tone(0.45f), outlineVariant = tone(0.22f), surfaceTint = bright
    )
}

private val presetLightSchemes: Map<ThemePresetId, ColorScheme> = mapOf(
    ThemePresetId.SAGE_GREEN to presetLightScheme(Color(0xFF2E7D54), Color(0xFFB7F2CB), Color(0xFF3B6E8C), Color(0xFFF3FAF5)),
    ThemePresetId.SUNSET_ORANGE to presetLightScheme(Color(0xFFB8591E), Color(0xFFFFDBC9), Color(0xFF8F6B1E), Color(0xFFFFF6F1)),
    ThemePresetId.PURPLE_PINK to presetLightScheme(Color(0xFF8E2DA8), Color(0xFFF8D8FF), Color(0xFFB0456E), Color(0xFFFDF4FE)),
    ThemePresetId.OCEAN_BLUE to presetLightScheme(Color(0xFF0F6FA8), Color(0xFFCBE6FF), Color(0xFF6E63B0), Color(0xFFF3F8FE)),
    ThemePresetId.SUNNY_YELLOW to presetLightScheme(Color(0xFF6B5B00), Color(0xFFFBE27A), Color(0xFF4F7A5E), Color(0xFFFFF9E8)),
    ThemePresetId.DARK_GREY to presetLightScheme(Color(0xFF424242), Color(0xFFDDDDDD), Color(0xFF757575), Color(0xFFF6F6F6))
)

private val presetDarkSchemes: Map<ThemePresetId, ColorScheme> = mapOf(
    ThemePresetId.SAGE_GREEN to presetDarkScheme(Color(0xFF2E7D54), Color(0xFFB7F2CB), Color(0xFF3B6E8C), Color(0xFF0F1511)),
    ThemePresetId.SUNSET_ORANGE to presetDarkScheme(Color(0xFFB8591E), Color(0xFFFFDBC9), Color(0xFF8F6B1E), Color(0xFF18110D)),
    ThemePresetId.PURPLE_PINK to presetDarkScheme(Color(0xFF8E2DA8), Color(0xFFF8D8FF), Color(0xFFB0456E), Color(0xFF171017)),
    ThemePresetId.OCEAN_BLUE to presetDarkScheme(Color(0xFF0F6FA8), Color(0xFFCBE6FF), Color(0xFF6E63B0), Color(0xFF0E1419)),
    ThemePresetId.SUNNY_YELLOW to presetDarkScheme(Color(0xFF6B5B00), Color(0xFFFBE27A), Color(0xFF4F7A5E), Color(0xFF15130A)),
    ThemePresetId.DARK_GREY to presetDarkScheme(Color(0xFF424242), Color(0xFFDDDDDD), Color(0xFF757575), Color(0xFF121212))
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
