package dev.rippo.app.data.local.storage

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.data.local.prefs.DataStoreRippoPreferencesRepository
import dev.rippo.app.data.local.prefs.RippoPreferenceKeys
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.data.local.prefs.RippoPreferencesDataStoreFactory
import dev.rippo.app.data.local.prefs.toRippoPreferences
import dev.rippo.app.data.local.prefs.writeRippoPreferencesState
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoPreferencesRepositoryTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private fun createRepository(scope: kotlinx.coroutines.CoroutineScope): DataStoreRippoPreferencesRepository {
        val prefsFile = File(tempFolder.root, "rippo_test.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { prefsFile }
        )
        return DataStoreRippoPreferencesRepository(dataStore)
    }

    @Test
    fun defaultsMatchFrozenContract() = runTest {
        val repo = createRepository(backgroundScope)
        val prefs = repo.preferencesFlow.first()

        assertEquals(RippoPreferences(), prefs)
        assertEquals(ThemeMode.SYSTEM, prefs.state.themeMode)
        assertEquals(DensityMode.COMPACT, prefs.state.densityMode)
        assertEquals(1.0f, prefs.state.fontScale, 0.001f)
        assertEquals(1.35f, prefs.state.lineHeightMultiplier, 0.001f)
        assertEquals(
            listOf(BottomTab.HOME, BottomTab.GROUPS, BottomTab.MESSAGE),
            prefs.state.visibleTabs
        )
        assertEquals(1.0f, prefs.state.defaultVideoSpeed, 0.001f)
        assertEquals("HD", prefs.state.defaultVideoQuality)
        assertEquals(30, prefs.state.historyRetentionDays)
        assertEquals(IpLocationPosition.HEADER_SUBLINE, prefs.state.ipLocationPosition)
    }

    @Test
    fun ipLocationPosition_defaultAndRoundTripThroughSetterApplyStateAndReset() = runTest {
        val repo = createRepository(backgroundScope)

        assertEquals(
            IpLocationPosition.HEADER_SUBLINE,
            repo.preferencesFlow.first().state.ipLocationPosition
        )

        repo.setIpLocationPosition(IpLocationPosition.FOOTER_ABOVE)
        assertEquals(
            IpLocationPosition.FOOTER_ABOVE,
            repo.preferencesFlow.first().state.ipLocationPosition
        )

        repo.setIpLocationPosition(IpLocationPosition.HIDDEN)
        assertEquals(
            IpLocationPosition.HIDDEN,
            repo.preferencesFlow.first().state.ipLocationPosition
        )

        repo.applyState(RippoPreferencesState(ipLocationPosition = IpLocationPosition.FOOTER_ABOVE))
        assertEquals(
            IpLocationPosition.FOOTER_ABOVE,
            repo.preferencesFlow.first().state.ipLocationPosition
        )

        repo.resetToDefaults()
        assertEquals(
            IpLocationPosition.HEADER_SUBLINE,
            repo.preferencesFlow.first().state.ipLocationPosition
        )
    }

    @Test
    fun ipLocationPosition_unknownKeyFallsBackToHeaderSubline_andWriteUsesStableKey() {
        val unknown = mutablePreferencesOf(
            RippoPreferenceKeys.IP_LOCATION_POSITION to "SOMEWHERE_ELSE"
        )
        assertEquals(
            IpLocationPosition.HEADER_SUBLINE,
            unknown.toRippoPreferences().state.ipLocationPosition
        )

        val lowerCase = mutablePreferencesOf(
            RippoPreferenceKeys.IP_LOCATION_POSITION to "footer_above"
        )
        assertEquals(
            IpLocationPosition.FOOTER_ABOVE,
            lowerCase.toRippoPreferences().state.ipLocationPosition
        )

        val written = mutablePreferencesOf()
        written.writeRippoPreferencesState(
            RippoPreferencesState(ipLocationPosition = IpLocationPosition.HIDDEN)
        )
        assertEquals("HIDDEN", written[RippoPreferenceKeys.IP_LOCATION_POSITION])
        assertEquals(
            IpLocationPosition.HIDDEN,
            written.toRippoPreferences().state.ipLocationPosition
        )
    }

    @Test
    fun detailCommentFocusOnEnter_defaultsFalseAndRoundTripsThroughSetterApplyStateAndReset() = runTest {
        val repo = createRepository(backgroundScope)

        assertFalse(repo.preferencesFlow.first().state.detailCommentFocusOnEnter)

        repo.setDetailCommentFocusOnEnter(true)
        assertTrue(repo.preferencesFlow.first().state.detailCommentFocusOnEnter)

        repo.setDetailCommentFocusOnEnter(false)
        assertFalse(repo.preferencesFlow.first().state.detailCommentFocusOnEnter)

        repo.applyState(RippoPreferencesState(detailCommentFocusOnEnter = true))
        assertTrue(repo.preferencesFlow.first().state.detailCommentFocusOnEnter)

        repo.resetToDefaults()
        assertFalse(repo.preferencesFlow.first().state.detailCommentFocusOnEnter)
    }

    @Test
    fun detailCommentFocusOnEnter_missingKeyDefaultsFalse_andWriteUsesStableKey() {
        assertFalse(mutablePreferencesOf().toRippoPreferences().state.detailCommentFocusOnEnter)

        val written = mutablePreferencesOf()
        written.writeRippoPreferencesState(RippoPreferencesState(detailCommentFocusOnEnter = true))
        assertEquals(true, written[RippoPreferenceKeys.DETAIL_COMMENT_FOCUS_ON_ENTER])
        assertTrue(written.toRippoPreferences().state.detailCommentFocusOnEnter)
    }

    @Test
    fun themeAndDensityUpdatesPersist() = runTest {
        val repo = createRepository(backgroundScope)

        repo.setThemeMode(ThemeMode.AMOLED_BLACK)
        repo.setDensityMode(DensityMode.COMFORTABLE)

        val updated = repo.preferencesFlow.first()
        assertEquals(ThemeMode.AMOLED_BLACK, updated.state.themeMode)
        assertEquals(DensityMode.COMFORTABLE, updated.state.densityMode)

        repo.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, repo.preferencesFlow.first().state.themeMode)
    }

    @Test
    fun typographyAndNavigationTogglesUpdate() = runTest {
        val repo = createRepository(backgroundScope)

        repo.setFontScale(1.25f)
        repo.setLineHeightMultiplier(1.5f)
        repo.setVisibleTabs(listOf(BottomTab.HOME, BottomTab.PROFILE))
        repo.setStartupTab(BottomTab.DISCOVER)

        val updated = repo.preferencesFlow.first()
        assertEquals(1.25f, updated.state.fontScale, 0.001f)
        assertEquals(1.5f, updated.state.lineHeightMultiplier, 0.001f)
        assertEquals(listOf(BottomTab.HOME, BottomTab.PROFILE), updated.state.visibleTabs)
        assertEquals(BottomTab.DISCOVER, updated.state.startupTab)
    }

    @Test
    fun defaultVideoQualityDefaultsToHdAndPersistsThroughSetterAndApplyState() = runTest {
        val repo = createRepository(backgroundScope)

        assertEquals("HD", repo.preferencesFlow.first().state.defaultVideoQuality)

        repo.setDefaultVideoQuality("FULL_HD")
        assertEquals("FULL_HD", repo.preferencesFlow.first().state.defaultVideoQuality)

        repo.setDefaultVideoQuality("SD")
        assertEquals("SD", repo.preferencesFlow.first().state.defaultVideoQuality)

        // applyState 同样写入 default_video_quality（重启后读取同 key）。
        repo.applyState(RippoPreferencesState(defaultVideoQuality = "FULL_HD"))
        assertEquals("FULL_HD", repo.preferencesFlow.first().state.defaultVideoQuality)

        repo.resetToDefaults()
        assertEquals("HD", repo.preferencesFlow.first().state.defaultVideoQuality)
    }

    @Test
    fun videoSpeedAndHistoryRetentionAreClamped() = runTest {
        val repo = createRepository(backgroundScope)

        repo.setDefaultVideoSpeed(3.5f)
        repo.setHistoryRetentionDays(-5)

        val clamped = repo.preferencesFlow.first()
        // W5B-1 将视频倍速上限放宽至 3.0x（0.5x..3.0x）。
        assertEquals(3.0f, clamped.state.defaultVideoSpeed, 0.001f)
        assertEquals(0, clamped.state.historyRetentionDays)

        repo.setDefaultVideoSpeed(0.1f)
        repo.setHistoryRetentionDays(90)

        val updated = repo.preferencesFlow.first()
        assertEquals(0.5f, updated.state.defaultVideoSpeed, 0.001f)
        assertEquals(90, updated.state.historyRetentionDays)
    }

    @Test
    fun historyRetentionZeroPersistsViaSetterAndApplyState() = runTest {
        val repo = createRepository(backgroundScope)

        repo.setHistoryRetentionDays(0)
        assertEquals(0, repo.preferencesFlow.first().state.historyRetentionDays)

        val zeroRetentionState = RippoPreferencesState(historyRetentionDays = 0)
        repo.applyState(zeroRetentionState)
        assertEquals(0, repo.preferencesFlow.first().state.historyRetentionDays)

        val negativeRetentionState = RippoPreferencesState(historyRetentionDays = -10)
        repo.applyState(negativeRetentionState)
        assertEquals(0, repo.preferencesFlow.first().state.historyRetentionDays)
    }

    @Test
    fun factoryCreateReusesSingletonDataStorePerPath() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = RippoPreferencesDataStoreFactory.create(context)
        val second = RippoPreferencesDataStoreFactory.create(context.applicationContext)

        assertSame(first, second)

        val repo1 = DataStoreRippoPreferencesRepository(first)
        val repo2 = DataStoreRippoPreferencesRepository(second)
        repo1.setHistoryRetentionDays(0)
        assertEquals(0, repo2.preferencesFlow.first().state.historyRetentionDays)
    }

    @Test
    fun applyStateAndResetToDefaults() = runTest {
        val repo = createRepository(backgroundScope)
        val customState = RippoPreferencesState(
            themeMode = ThemeMode.DARK,
            densityMode = DensityMode.STANDARD,
            fontScale = 1.15f,
            lineHeightMultiplier = 1.45f,
            showAbsoluteTime = true,
            showSourceTail = false,
            visibleTabs = listOf(BottomTab.HOME, BottomTab.MESSAGE),
            startupTab = BottomTab.MESSAGE,
            autoHideTopBar = false,
            doubleTapHomeRefresh = false,
            unwatermarkedOriginalSave = false,
            autoPlayLivePhoto = false,
            defaultVideoSpeed = 1.5f,
            historyRetentionDays = 14
        )

        repo.applyState(customState)
        assertEquals(customState, repo.preferencesFlow.first().state)

        repo.resetToDefaults()
        assertEquals(RippoPreferences(), repo.preferencesFlow.first())
    }
}
