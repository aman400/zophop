package dev.zophop.core.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    @Test
    fun themeModeFromId_handlesCaseAndUnknownFallback() {
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromId(null))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromId("unknown"))
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.fromId("light"))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromId("DARK"))
    }

    @Test
    fun themePaletteFromId_handlesCaseAndUnknownFallback() {
        assertEquals(AppThemePalette.EMERALD_AMBER, AppThemePalette.fromId(null))
        assertEquals(AppThemePalette.EMERALD_AMBER, AppThemePalette.fromId("nonexistent"))
        assertEquals(AppThemePalette.OCEAN_CYAN, AppThemePalette.fromId("ocean_cyan"))
        assertEquals(AppThemePalette.INDIGO_VIOLET, AppThemePalette.fromId("INDIGO_VIOLET"))
        assertEquals(AppThemePalette.CRIMSON_CORAL, AppThemePalette.fromId("CRIMSON_CORAL"))
        assertEquals(AppThemePalette.FOREST_CITRUS, AppThemePalette.fromId("FOREST_CITRUS"))
        assertEquals(AppThemePalette.SLATE_GRAPHITE, AppThemePalette.fromId("SLATE_GRAPHITE"))
        assertEquals(AppThemePalette.DYNAMIC, AppThemePalette.fromId("DYNAMIC"))
    }

    @Test
    fun availablePalettes_filtersDynamicBasedOnApiSupport() {
        val withoutDynamic = AppThemePalette.availablePalettes(supportsDynamicColor = false)
        assertFalse(withoutDynamic.contains(AppThemePalette.DYNAMIC))
        assertEquals(6, withoutDynamic.size)

        val withDynamic = AppThemePalette.availablePalettes(supportsDynamicColor = true)
        assertTrue(withDynamic.contains(AppThemePalette.DYNAMIC))
        assertEquals(7, withDynamic.size)
    }

    @Test
    fun allCuratedPalettes_haveDistinctLightAndDarkPrimaryColors() {
        val curated = AppThemePalette.availablePalettes(supportsDynamicColor = false)
        val lightPrimaries = curated.map { it.lightColorScheme.primary }.toSet()
        val darkPrimaries = curated.map { it.darkColorScheme.primary }.toSet()
        assertEquals(curated.size, lightPrimaries.size)
        assertEquals(curated.size, darkPrimaries.size)

        curated.forEach { palette ->
            assertNotEquals(
                "Expected distinct light/dark background for ${palette.name}",
                palette.lightColorScheme.background,
                palette.darkColorScheme.background,
            )
        }
    }

    @Test
    fun allCuratedPalettes_overrideSurfaceContainerAndOutlineTokens() {
        val m3DefaultLightContainer = Color(0xFFF3EDF7)
        val m3DefaultLightOutlineVariant = Color(0xFFCAC4D0)
        val m3DefaultDarkContainer = Color(0xFF211F26)

        val curated = AppThemePalette.availablePalettes(supportsDynamicColor = false)
        curated.forEach { palette ->
            assertNotEquals(
                "Expected custom light surfaceContainer for ${palette.name}",
                m3DefaultLightContainer,
                palette.lightColorScheme.surfaceContainer,
            )
            assertNotEquals(
                "Expected custom light outlineVariant for ${palette.name}",
                m3DefaultLightOutlineVariant,
                palette.lightColorScheme.outlineVariant,
            )
            assertNotEquals(
                "Expected custom dark surfaceContainer for ${palette.name}",
                m3DefaultDarkContainer,
                palette.darkColorScheme.surfaceContainer,
            )
        }
    }

    @Test
    fun timeFormatFromId_andFormatters_support12HourDefaultAnd24Hour() {
        assertEquals(AppTimeFormat.HOUR_12, AppTimeFormat.fromId(null))
        assertEquals(AppTimeFormat.HOUR_12, AppTimeFormat.fromId("unknown"))
        assertEquals(AppTimeFormat.HOUR_12, AppTimeFormat.fromId("12h"))
        assertEquals(AppTimeFormat.HOUR_24, AppTimeFormat.fromId("24H"))
        assertEquals(AppTimeFormat.SYSTEM, AppTimeFormat.fromId("system"))

        val cal =
            java.util.Calendar.getInstance().apply {
                set(2026, java.util.Calendar.DECEMBER, 9, 14, 5, 9)
                set(java.util.Calendar.MILLISECOND, 0)
            }
        val millis = cal.timeInMillis
        val locale = java.util.Locale.US

        assertEquals("2:05 PM", formatClockTime(millis, use24Hour = false, includeSeconds = false, locale = locale))
        assertEquals("2:05:09 PM", formatClockTime(millis, use24Hour = false, includeSeconds = true, locale = locale))
        assertEquals("14:05", formatClockTime(millis, use24Hour = true, includeSeconds = false, locale = locale))
        assertEquals("14:05:09", formatClockTime(millis, use24Hour = true, includeSeconds = true, locale = locale))
        assertEquals("Dec 9, 2:05:09 PM", formatShortDateTime(millis, use24Hour = false, locale = locale))
        assertEquals("Dec 9, 14:05:09", formatShortDateTime(millis, use24Hour = true, locale = locale))
        assertEquals("Dec 9, 2026 • 2:05:09 PM", formatFullDateTime(millis, use24Hour = false, locale = locale))
        assertEquals("Dec 9, 2026 • 14:05:09", formatFullDateTime(millis, use24Hour = true, locale = locale))
    }
}
