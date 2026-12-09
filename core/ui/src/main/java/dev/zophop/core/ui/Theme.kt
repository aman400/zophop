@file:Suppress("MagicNumber")

package dev.zophop.core.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Workflow & Global Brand Color Palette (Emerald & Amber)
val EditorPrimaryEmerald = Color(0xFF059669)
val EditorPrimaryEmeraldDark = Color(0xFF10B981)

val EditorSecondaryAmber = Color(0xFFD97706)
val EditorSecondaryAmberDark = Color(0xFFF59E0B)

val EditorDarkColorScheme =
    darkColorScheme(
        primary = EditorPrimaryEmeraldDark,
        onPrimary = Color(0xFF022C22),
        primaryContainer = Color(0xFF064E3B),
        onPrimaryContainer = Color(0xFFD1FAE5),
        secondary = EditorSecondaryAmberDark,
        onSecondary = Color(0xFF451A03),
        secondaryContainer = Color(0xFF78350F),
        onSecondaryContainer = Color(0xFFFEF3C7),
        background = Color(0xFF090D16),
        onBackground = Color(0xFFF8FAFC),
        surface = Color(0xFF111827),
        onSurface = Color(0xFFF8FAFC),
        surfaceVariant = Color(0xFF1F2937),
        onSurfaceVariant = Color(0xFF9CA3AF),
        surfaceContainerLowest = Color(0xFF090D16),
        surfaceContainerLow = Color(0xFF0F1522),
        surfaceContainer = Color(0xFF151D2C),
        surfaceContainerHigh = Color(0xFF1C2536),
        surfaceContainerHighest = Color(0xFF242E42),
        outline = Color(0xFF4B5563),
        outlineVariant = Color(0xFF2D3748),
    )

val EditorLightColorScheme =
    lightColorScheme(
        primary = EditorPrimaryEmerald,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD1FAE5),
        onPrimaryContainer = Color(0xFF064E3B),
        secondary = EditorSecondaryAmber,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFEF3C7),
        onSecondaryContainer = Color(0xFF78350F),
        background = Color(0xFFF4F8F6),
        onBackground = Color(0xFF0F172A),
        surface = Color.White,
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFE5EFEA),
        onSurfaceVariant = Color(0xFF475569),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF6FAF8),
        surfaceContainer = Color(0xFFEEF5F1),
        surfaceContainerHigh = Color(0xFFE6EFEA),
        surfaceContainerHighest = Color(0xFFDEE9E3),
        outline = Color(0xFF94A3B8),
        outlineVariant = Color(0xFFCBD5E1),
    )

private val OceanLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF0284C7),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE0F2FE),
        onPrimaryContainer = Color(0xFF0C4A6E),
        secondary = Color(0xFF0D9488),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFCCFBF1),
        onSecondaryContainer = Color(0xFF115E59),
        background = Color(0xFFF3F8FC),
        onBackground = Color(0xFF0F172A),
        surface = Color.White,
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFE2EBF3),
        onSurfaceVariant = Color(0xFF475569),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF6FAFD),
        surfaceContainer = Color(0xFFEDF4FA),
        surfaceContainerHigh = Color(0xFFE4EEF6),
        surfaceContainerHighest = Color(0xFFDCE7F2),
        outline = Color(0xFF94A3B8),
        outlineVariant = Color(0xFFCBD5E1),
    )

private val OceanDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFF38BDF8),
        onPrimary = Color(0xFF082F49),
        primaryContainer = Color(0xFF075985),
        onPrimaryContainer = Color(0xFFE0F2FE),
        secondary = Color(0xFF2DD4BF),
        onSecondary = Color(0xFF042F2E),
        secondaryContainer = Color(0xFF115E59),
        onSecondaryContainer = Color(0xFFCCFBF1),
        background = Color(0xFF08101A),
        onBackground = Color(0xFFF1F5F9),
        surface = Color(0xFF0F172A),
        onSurface = Color(0xFFF1F5F9),
        surfaceVariant = Color(0xFF1E293B),
        onSurfaceVariant = Color(0xFF94A3B8),
        surfaceContainerLowest = Color(0xFF08101A),
        surfaceContainerLow = Color(0xFF0D1524),
        surfaceContainer = Color(0xFF131D2E),
        surfaceContainerHigh = Color(0xFF1A2538),
        surfaceContainerHighest = Color(0xFF222F44),
        outline = Color(0xFF475569),
        outlineVariant = Color(0xFF2A364B),
    )

private val IndigoLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF4F46E5),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE0E7FF),
        onPrimaryContainer = Color(0xFF312E81),
        secondary = Color(0xFF9333EA),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF3E8FF),
        onSecondaryContainer = Color(0xFF581C87),
        background = Color(0xFFF6F6FC),
        onBackground = Color(0xFF111827),
        surface = Color.White,
        onSurface = Color(0xFF111827),
        surfaceVariant = Color(0xFFE6E8F4),
        onSurfaceVariant = Color(0xFF4B5563),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF8F8FD),
        surfaceContainer = Color(0xFFF0F1FA),
        surfaceContainerHigh = Color(0xFFE8EAF6),
        surfaceContainerHighest = Color(0xFFE0E3F2),
        outline = Color(0xFF9CA3AF),
        outlineVariant = Color(0xFFD1D5DB),
    )

private val IndigoDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFF818CF8),
        onPrimary = Color(0xFF1E1B4B),
        primaryContainer = Color(0xFF3730A3),
        onPrimaryContainer = Color(0xFFE0E7FF),
        secondary = Color(0xFFC084FC),
        onSecondary = Color(0xFF3B0764),
        secondaryContainer = Color(0xFF6B21A8),
        onSecondaryContainer = Color(0xFFF3E8FF),
        background = Color(0xFF0B0B17),
        onBackground = Color(0xFFF5F3FF),
        surface = Color(0xFF131426),
        onSurface = Color(0xFFF5F3FF),
        surfaceVariant = Color(0xFF1E1F36),
        onSurfaceVariant = Color(0xFFA5B4FC),
        surfaceContainerLowest = Color(0xFF0B0B17),
        surfaceContainerLow = Color(0xFF111222),
        surfaceContainer = Color(0xFF17182C),
        surfaceContainerHigh = Color(0xFF1E2038),
        surfaceContainerHighest = Color(0xFF262844),
        outline = Color(0xFF4F5173),
        outlineVariant = Color(0xFF2C2E4A),
    )

private val CrimsonLightColorScheme =
    lightColorScheme(
        primary = Color(0xFFDC2626),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFEE2E2),
        onPrimaryContainer = Color(0xFF7F1D1D),
        secondary = Color(0xFFEA580C),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFEDD5),
        onSecondaryContainer = Color(0xFF7C2D12),
        background = Color(0xFFFCF6F6),
        onBackground = Color(0xFF18181B),
        surface = Color.White,
        onSurface = Color(0xFF18181B),
        surfaceVariant = Color(0xFFF3E7E7),
        onSurfaceVariant = Color(0xFF52525B),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFDF8F8),
        surfaceContainer = Color(0xFFF8EFEF),
        surfaceContainerHigh = Color(0xFFF2E6E6),
        surfaceContainerHighest = Color(0xFFEBDDDD),
        outline = Color(0xFFA1A1AA),
        outlineVariant = Color(0xFFE4D8D8),
    )

private val CrimsonDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFFF87171),
        onPrimary = Color(0xFF450A0A),
        primaryContainer = Color(0xFF991B1B),
        onPrimaryContainer = Color(0xFFFEE2E2),
        secondary = Color(0xFFFB923C),
        onSecondary = Color(0xFF431407),
        secondaryContainer = Color(0xFF9A3412),
        onSecondaryContainer = Color(0xFFFFEDD5),
        background = Color(0xFF140B0D),
        onBackground = Color(0xFFFEF2F2),
        surface = Color(0xFF1F1215),
        onSurface = Color(0xFFFEF2F2),
        surfaceVariant = Color(0xFF2D1A1E),
        onSurfaceVariant = Color(0xFFFCA5A5),
        surfaceContainerLowest = Color(0xFF140B0D),
        surfaceContainerLow = Color(0xFF1C1013),
        surfaceContainer = Color(0xFF241518),
        surfaceContainerHigh = Color(0xFF2E1B1F),
        surfaceContainerHighest = Color(0xFF382226),
        outline = Color(0xFF6B4248),
        outlineVariant = Color(0xFF3F262A),
    )

private val ForestCitrusLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF0F766E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFCCFBF1),
        onPrimaryContainer = Color(0xFF134E4A),
        secondary = Color(0xFF65A30D),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFECFCCB),
        onSecondaryContainer = Color(0xFF365314),
        background = Color(0xFFF3F9F8),
        onBackground = Color(0xFF0F172A),
        surface = Color.White,
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFE1F0EE),
        onSurfaceVariant = Color(0xFF475569),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF6FBFA),
        surfaceContainer = Color(0xFFECF5F4),
        surfaceContainerHigh = Color(0xFFE3EFED),
        surfaceContainerHighest = Color(0xFFDAE8E6),
        outline = Color(0xFF94A3B8),
        outlineVariant = Color(0xFFCBD5E1),
    )

private val ForestCitrusDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFF2DD4BF),
        onPrimary = Color(0xFF042F2E),
        primaryContainer = Color(0xFF115E59),
        onPrimaryContainer = Color(0xFFCCFBF1),
        secondary = Color(0xFFA3E635),
        onSecondary = Color(0xFF1A2E05),
        secondaryContainer = Color(0xFF3F6212),
        onSecondaryContainer = Color(0xFFECFCCB),
        background = Color(0xFF071211),
        onBackground = Color(0xFFF0FDFA),
        surface = Color(0xFF0E1D1B),
        onSurface = Color(0xFFF0FDFA),
        surfaceVariant = Color(0xFF172B29),
        onSurfaceVariant = Color(0xFF99F6E4),
        surfaceContainerLowest = Color(0xFF071211),
        surfaceContainerLow = Color(0xFF0C1A18),
        surfaceContainer = Color(0xFF112321),
        surfaceContainerHigh = Color(0xFF172C2A),
        surfaceContainerHighest = Color(0xFF1F3634),
        outline = Color(0xFF3F5E5B),
        outlineVariant = Color(0xFF233B38),
    )

private val SlateLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF334155),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE2E8F0),
        onPrimaryContainer = Color(0xFF0F172A),
        secondary = Color(0xFF64748B),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF1F5F9),
        onSecondaryContainer = Color(0xFF334155),
        background = Color(0xFFF6F8FA),
        onBackground = Color(0xFF0F172A),
        surface = Color.White,
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFE2E8F0),
        onSurfaceVariant = Color(0xFF475569),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF8FAFC),
        surfaceContainer = Color(0xFFF1F5F9),
        surfaceContainerHigh = Color(0xFFE2E8F0),
        surfaceContainerHighest = Color(0xFFCBD5E1),
        outline = Color(0xFF94A3B8),
        outlineVariant = Color(0xFFCBD5E1),
    )

private val SlateDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFFCBD5E1),
        onPrimary = Color(0xFF0F172A),
        primaryContainer = Color(0xFF334155),
        onPrimaryContainer = Color(0xFFF8FAFC),
        secondary = Color(0xFF94A3B8),
        onSecondary = Color(0xFF0F172A),
        secondaryContainer = Color(0xFF1E293B),
        onSecondaryContainer = Color(0xFFE2E8F0),
        background = Color(0xFF0A0D12),
        onBackground = Color(0xFFF8FAFC),
        surface = Color(0xFF11161F),
        onSurface = Color(0xFFF8FAFC),
        surfaceVariant = Color(0xFF1E2532),
        onSurfaceVariant = Color(0xFF94A3B8),
        surfaceContainerLowest = Color(0xFF0A0D12),
        surfaceContainerLow = Color(0xFF10151D),
        surfaceContainer = Color(0xFF161C26),
        surfaceContainerHigh = Color(0xFF1D2430),
        surfaceContainerHighest = Color(0xFF252D3B),
        outline = Color(0xFF475569),
        outlineVariant = Color(0xFF2B3444),
    )

enum class AppThemeMode(
    val id: String,
    val label: String,
) {
    SYSTEM("SYSTEM", "System"),
    LIGHT("LIGHT", "Light"),
    DARK("DARK", "Dark"),
    ;

    companion object {
        fun fromId(id: String?): AppThemeMode = entries.find { it.id.equals(id, ignoreCase = true) } ?: SYSTEM
    }
}

enum class AppThemePalette(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val previewPrimary: Color,
    val previewSecondary: Color,
    val previewSurface: Color,
    val lightColorScheme: ColorScheme,
    val darkColorScheme: ColorScheme,
) {
    EMERALD_AMBER(
        id = "EMERALD_AMBER",
        displayName = "Emerald & Amber",
        subtitle = "ZopHop classic green & gold",
        previewPrimary = Color(0xFF059669),
        previewSecondary = Color(0xFFD97706),
        previewSurface = Color(0xFFECFDF5),
        lightColorScheme = EditorLightColorScheme,
        darkColorScheme = EditorDarkColorScheme,
    ),
    OCEAN_CYAN(
        id = "OCEAN_CYAN",
        displayName = "Ocean & Teal",
        subtitle = "Crisp sky blue & coastal teal",
        previewPrimary = Color(0xFF0284C7),
        previewSecondary = Color(0xFF0D9488),
        previewSurface = Color(0xFFE0F2FE),
        lightColorScheme = OceanLightColorScheme,
        darkColorScheme = OceanDarkColorScheme,
    ),
    INDIGO_VIOLET(
        id = "INDIGO_VIOLET",
        displayName = "Indigo & Violet",
        subtitle = "Electric indigo & soft plum",
        previewPrimary = Color(0xFF4F46E5),
        previewSecondary = Color(0xFF9333EA),
        previewSurface = Color(0xFFE0E7FF),
        lightColorScheme = IndigoLightColorScheme,
        darkColorScheme = IndigoDarkColorScheme,
    ),
    CRIMSON_CORAL(
        id = "CRIMSON_CORAL",
        displayName = "Crimson & Coral",
        subtitle = "Bold ruby & warm sunset",
        previewPrimary = Color(0xFFDC2626),
        previewSecondary = Color(0xFFEA580C),
        previewSurface = Color(0xFFFEE2E2),
        lightColorScheme = CrimsonLightColorScheme,
        darkColorScheme = CrimsonDarkColorScheme,
    ),
    FOREST_CITRUS(
        id = "FOREST_CITRUS",
        displayName = "Forest & Citrus",
        subtitle = "Deep pine teal & fresh lime",
        previewPrimary = Color(0xFF0F766E),
        previewSecondary = Color(0xFF65A30D),
        previewSurface = Color(0xFFCCFBF1),
        lightColorScheme = ForestCitrusLightColorScheme,
        darkColorScheme = ForestCitrusDarkColorScheme,
    ),
    SLATE_GRAPHITE(
        id = "SLATE_GRAPHITE",
        displayName = "Slate & Steel",
        subtitle = "Minimal monochrome charcoal",
        previewPrimary = Color(0xFF334155),
        previewSecondary = Color(0xFF64748B),
        previewSurface = Color(0xFFE2E8F0),
        lightColorScheme = SlateLightColorScheme,
        darkColorScheme = SlateDarkColorScheme,
    ),
    DYNAMIC(
        id = "DYNAMIC",
        displayName = "Material You",
        subtitle = "Matches device wallpaper",
        previewPrimary = Color(0xFF6750A4),
        previewSecondary = Color(0xFF006A6A),
        previewSurface = Color(0xFFEADDFF),
        lightColorScheme = EditorLightColorScheme,
        darkColorScheme = EditorDarkColorScheme,
    ),
    ;

    companion object {
        fun fromId(id: String?): AppThemePalette =
            entries.find { it.id.equals(id, ignoreCase = true) } ?: EMERALD_AMBER

        fun availablePalettes(supportsDynamicColor: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S): List<AppThemePalette> =
            if (supportsDynamicColor) {
                entries.toList()
            } else {
                entries.filterNot { it == DYNAMIC }
            }
    }
}

enum class AppTimeFormat(
    val id: String,
    val label: String,
) {
    HOUR_12(id = "12H", label = "12-Hour"),
    HOUR_24(id = "24H", label = "24-Hour"),
    SYSTEM(id = "SYSTEM", label = "System"),
    ;

    companion object {
        fun fromId(id: String?): AppTimeFormat =
            entries.find { it.id.equals(id, ignoreCase = true) } ?: HOUR_12
    }
}

val LocalAppIsDark = compositionLocalOf<Boolean?> { null }
val LocalAppTimeFormat = compositionLocalOf { AppTimeFormat.HOUR_12 }

@Composable
fun resolveDarkTheme(themeMode: AppThemeMode): Boolean =
    when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

fun resolveColorScheme(
    context: Context,
    palette: AppThemePalette,
    darkTheme: Boolean,
): ColorScheme {
    if (palette == AppThemePalette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        return if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    return if (darkTheme) palette.darkColorScheme else palette.lightColorScheme
}

@Composable
fun ZopHopTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themePalette: AppThemePalette = AppThemePalette.EMERALD_AMBER,
    timeFormat: AppTimeFormat = LocalAppTimeFormat.current,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = resolveColorScheme(context = context, palette = themePalette, darkTheme = darkTheme)

    CompositionLocalProvider(
        LocalAppIsDark provides darkTheme,
        LocalAppTimeFormat provides timeFormat,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

@Composable
fun ZopHopTheme(
    themeMode: AppThemeMode,
    themePalette: AppThemePalette = AppThemePalette.EMERALD_AMBER,
    timeFormat: AppTimeFormat = LocalAppTimeFormat.current,
    content: @Composable () -> Unit,
) {
    ZopHopTheme(
        darkTheme = resolveDarkTheme(themeMode),
        themePalette = themePalette,
        timeFormat = timeFormat,
        content = content,
    )
}
