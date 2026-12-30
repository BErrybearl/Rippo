package dev.rippo.app.core

import dev.rippo.app.core.network.shouldAutoPlayMedia
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.data.media.ImageUploadCompressor
import dev.rippo.app.data.media.computeScaledDimensions
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.resolveEffectiveThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave5ThemeNetworkUploadTest {

    // ------------------------------------------------------------------
    // resolveEffectiveThemeMode
    // ------------------------------------------------------------------

    @Test
    fun autoNight_overnightWindow_overridesLightAndReturnsConfiguredNightTheme() {
        val slatePrefs = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                nightModeFollowSystem = false,
                autoNightEnabled = true,
                nightStartMinute = 22 * 60,
                nightEndMinute = 6 * 60,
                nightBackground = "slate",
                defaultNightTheme = "DARK_SLATE",
            )
        )
        assertEquals(ThemeMode.DARK, resolveEffectiveThemeMode(slatePrefs, isSystemDark = false, nowMinuteOfDay = 22 * 60))
        assertEquals(ThemeMode.DARK, resolveEffectiveThemeMode(slatePrefs, isSystemDark = false, nowMinuteOfDay = 23 * 60 + 30))
        assertEquals(ThemeMode.DARK, resolveEffectiveThemeMode(slatePrefs, isSystemDark = false, nowMinuteOfDay = 0))
        assertEquals(ThemeMode.DARK, resolveEffectiveThemeMode(slatePrefs, isSystemDark = false, nowMinuteOfDay = 5 * 60 + 59))

        // Outside [22:00, 06:00) falls back to explicit LIGHT.
        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(slatePrefs, isSystemDark = true, nowMinuteOfDay = 6 * 60))
        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(slatePrefs, isSystemDark = false, nowMinuteOfDay = 12 * 60))
        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(slatePrefs, isSystemDark = true, nowMinuteOfDay = 21 * 60 + 59))
    }

    @Test
    fun autoNight_amoledViaNightBackgroundOrDefaultNightTheme_returnsAmoledBlack() {
        val byNightBackground = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                nightModeFollowSystem = false,
                autoNightEnabled = true,
                nightStartMinute = 22 * 60,
                nightEndMinute = 6 * 60,
                nightBackground = "amoled",
                defaultNightTheme = "DARK_SLATE",
            )
        )
        val byDefaultNightTheme = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                nightModeFollowSystem = false,
                autoNightEnabled = true,
                nightStartMinute = 22 * 60,
                nightEndMinute = 6 * 60,
                nightBackground = "slate",
                defaultNightTheme = "AMOLED_BLACK",
            )
        )

        assertEquals(
            ThemeMode.AMOLED_BLACK,
            resolveEffectiveThemeMode(byNightBackground, isSystemDark = false, nowMinuteOfDay = 23 * 60),
        )
        assertEquals(
            ThemeMode.AMOLED_BLACK,
            resolveEffectiveThemeMode(byDefaultNightTheme, isSystemDark = false, nowMinuteOfDay = 2 * 60),
        )
    }

    @Test
    fun autoNight_sameDayAndEmptyWindow_behaveCorrectly() {
        val daytimeWindow = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                nightModeFollowSystem = false,
                autoNightEnabled = true,
                nightStartMinute = 8 * 60,
                nightEndMinute = 18 * 60,
                nightBackground = "slate",
                defaultNightTheme = "DARK_SLATE",
            )
        )
        assertEquals(ThemeMode.DARK, resolveEffectiveThemeMode(daytimeWindow, isSystemDark = false, nowMinuteOfDay = 12 * 60))
        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(daytimeWindow, isSystemDark = false, nowMinuteOfDay = 18 * 60))

        val emptyWindow = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                nightModeFollowSystem = false,
                autoNightEnabled = true,
                nightStartMinute = 22 * 60,
                nightEndMinute = 22 * 60,
            )
        )
        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(emptyWindow, isSystemDark = true, nowMinuteOfDay = 22 * 60))
    }

    @Test
    fun followSystem_mapsSystemDarkToNightBackgroundAndSystemLightToLight() {
        val slateFollowSystem = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                nightModeFollowSystem = true,
                autoNightEnabled = false,
                nightBackground = "slate",
                defaultNightTheme = "DARK_SLATE",
            )
        )
        val amoledFollowSystem = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = ThemeMode.LIGHT,
                nightModeFollowSystem = true,
                autoNightEnabled = false,
                nightBackground = "amoled",
                defaultNightTheme = "DARK_SLATE",
            )
        )

        assertEquals(ThemeMode.DARK, resolveEffectiveThemeMode(slateFollowSystem, isSystemDark = true, nowMinuteOfDay = 14 * 60))
        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(slateFollowSystem, isSystemDark = false, nowMinuteOfDay = 14 * 60))
        assertEquals(ThemeMode.AMOLED_BLACK, resolveEffectiveThemeMode(amoledFollowSystem, isSystemDark = true, nowMinuteOfDay = 14 * 60))
        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(amoledFollowSystem, isSystemDark = false, nowMinuteOfDay = 14 * 60))
    }

    @Test
    fun manualThemeMode_honorsExplicitSelectionWhenAutoAndFollowSystemDisabled() {
        fun prefsFor(mode: ThemeMode, defaultNight: String = "DARK_SLATE") = RippoPreferences(
            state = RippoPreferencesState(
                themeMode = mode,
                nightModeFollowSystem = false,
                autoNightEnabled = false,
                nightBackground = "slate",
                defaultNightTheme = defaultNight,
            )
        )

        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(prefsFor(ThemeMode.LIGHT), isSystemDark = true, nowMinuteOfDay = 23 * 60))
        assertEquals(ThemeMode.DARK, resolveEffectiveThemeMode(prefsFor(ThemeMode.DARK), isSystemDark = false, nowMinuteOfDay = 10 * 60))
        assertEquals(ThemeMode.AMOLED_BLACK, resolveEffectiveThemeMode(prefsFor(ThemeMode.AMOLED_BLACK), isSystemDark = false, nowMinuteOfDay = 10 * 60))
        assertEquals(ThemeMode.LIGHT, resolveEffectiveThemeMode(prefsFor(ThemeMode.SYSTEM), isSystemDark = false, nowMinuteOfDay = 10 * 60))
        assertEquals(ThemeMode.DARK, resolveEffectiveThemeMode(prefsFor(ThemeMode.SYSTEM), isSystemDark = true, nowMinuteOfDay = 10 * 60))
        assertEquals(
            ThemeMode.AMOLED_BLACK,
            resolveEffectiveThemeMode(prefsFor(ThemeMode.SYSTEM, defaultNight = "AMOLED_BLACK"), isSystemDark = true, nowMinuteOfDay = 10 * 60),
        )
    }

    // ------------------------------------------------------------------
    // shouldAutoPlayMedia
    // ------------------------------------------------------------------

    @Test
    fun shouldAutoPlayMedia_handlesAllModesAndCaseVariants() {
        assertFalse(shouldAutoPlayMedia("NEVER", isWifi = true))
        assertFalse(shouldAutoPlayMedia("never", isWifi = false))

        assertTrue(shouldAutoPlayMedia("ALWAYS", isWifi = true))
        assertTrue(shouldAutoPlayMedia(" always ", isWifi = false))

        assertTrue(shouldAutoPlayMedia("WIFI_ONLY", isWifi = true))
        assertFalse(shouldAutoPlayMedia("WIFI_ONLY", isWifi = false))

        assertTrue(shouldAutoPlayMedia("WIFI", isWifi = true))
        assertFalse(shouldAutoPlayMedia("wifi", isWifi = false))

        // Unknown value falls back to Wi-Fi-only behavior.
        assertTrue(shouldAutoPlayMedia("UNKNOWN", isWifi = true))
        assertFalse(shouldAutoPlayMedia("UNKNOWN", isWifi = false))
    }

    // ------------------------------------------------------------------
    // computeScaledDimensions & ImageUploadCompressor specs
    // ------------------------------------------------------------------

    @Test
    fun computeScaledDimensions_originalNeverDownscales() {
        assertEquals(4000 to 3000, computeScaledDimensions(4000, 3000, "ORIGINAL"))
        assertEquals(6000 to 4000, computeScaledDimensions(6000, 4000, "original"))
        assertEquals(95, ImageUploadCompressor.jpegQualityFor("ORIGINAL"))
    }

    @Test
    fun computeScaledDimensions_highAndStandardPreserveAspectAndNeverUpscale() {
        assertEquals(1920 to 960, computeScaledDimensions(3840, 1920, "HIGH"))
        assertEquals(960 to 1920, computeScaledDimensions(2000, 4000, "HIGH"))
        assertEquals(1600 to 1200, computeScaledDimensions(1600, 1200, "HIGH"))
        assertEquals(85, ImageUploadCompressor.jpegQualityFor("HIGH"))

        assertEquals(1280 to 640, computeScaledDimensions(2560, 1280, "STANDARD"))
        assertEquals(640 to 1280, computeScaledDimensions(1280, 2560, "SAVER"))
        assertEquals(1000 to 800, computeScaledDimensions(1000, 800, "STANDARD"))
        assertEquals(72, ImageUploadCompressor.jpegQualityFor("STANDARD"))
        assertEquals(72, ImageUploadCompressor.jpegQualityFor("SAVER"))
    }

    @Test
    fun computeScaledDimensions_guardsInvalidAndExtremeDimensions() {
        assertEquals(0 to 0, computeScaledDimensions(0, 1000, "HIGH"))
        assertEquals(0 to 0, computeScaledDimensions(1000, -1, "STANDARD"))
        assertEquals(1920 to 1, computeScaledDimensions(50000, 1, "HIGH"))
    }
}
