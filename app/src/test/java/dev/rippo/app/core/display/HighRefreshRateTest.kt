package dev.rippo.app.core.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HighRefreshRateTest {

    private fun mode(
        id: Int,
        width: Int = 1080,
        height: Int = 2400,
        refreshRate: Float,
    ) = DisplayRefreshMode(id, width, height, refreshRate)

    @Test
    fun sixtyHzOnly_returnsNull_andNeverTouchesWindow() {
        val modes = listOf(
            mode(1, refreshRate = 60f),
            mode(2, width = 1440, height = 3200, refreshRate = 60f),
        )
        assertNull(selectHighRefreshModeId(modes, currentModeId = 1))
    }

    @Test
    fun ninetyAndOneTwentyHz_picksHighestRefresh() {
        val modes = listOf(
            mode(1, refreshRate = 60f),
            mode(2, refreshRate = 90f),
            mode(3, refreshRate = 120f),
        )
        assertEquals(3, selectHighRefreshModeId(modes, currentModeId = 1))
        // 已经在 90Hz 时仍可升到 120Hz。
        assertEquals(3, selectHighRefreshModeId(modes, currentModeId = 2))
        // 已是最高刷新率则不再改动。
        assertNull(selectHighRefreshModeId(modes, currentModeId = 3))
    }

    @Test
    fun ninetyHzOnly_picksNinety() {
        val modes = listOf(
            mode(1, refreshRate = 60f),
            mode(2, refreshRate = 90f),
        )
        assertEquals(2, selectHighRefreshModeId(modes, currentModeId = 1))
    }

    @Test
    fun sameHighestRefresh_multipleResolutions_picksCurrentResolutionOnly() {
        val modes = listOf(
            mode(1, width = 1080, height = 2400, refreshRate = 60f),
            mode(2, width = 1080, height = 2400, refreshRate = 120f),
            mode(3, width = 1440, height = 3200, refreshRate = 120f),
            mode(4, width = 1440, height = 3200, refreshRate = 60f),
        )
        assertEquals(2, selectHighRefreshModeId(modes, currentModeId = 1))
        // 当前是 1440x3200@60 时，同样只选 1440x3200@120，不跳到别的分辨率。
        assertEquals(3, selectHighRefreshModeId(modes, currentModeId = 4))
    }

    @Test
    fun highRefreshOnlyAtDifferentAspectRatio_isIgnoredToAvoidJump() {
        val modes = listOf(
            mode(1, width = 1080, height = 2400, refreshRate = 60f),
            mode(2, width = 1080, height = 1920, refreshRate = 120f),
            mode(3, width = 1440, height = 2560, refreshRate = 120f),
        )
        assertNull(selectHighRefreshModeId(modes, currentModeId = 1))
    }

    @Test
    fun currentModeMissingOrInvalid_isSafe() {
        val modes = listOf(
            mode(1, refreshRate = 60f),
            mode(2, refreshRate = 120f),
        )
        assertNull(selectHighRefreshModeId(modes, currentModeId = 99))
        assertNull(selectHighRefreshModeId(emptyList(), currentModeId = 1))
        // 当前 modeId 指向的宽度非法时视为无效，不切换。
        val invalidCurrent = listOf(
            DisplayRefreshMode(modeId = 1, width = 0, height = 2400, refreshRate = 60f),
            mode(2, refreshRate = 120f),
        )
        assertNull(selectHighRefreshModeId(invalidCurrent, currentModeId = 1))
    }

    @Test
    fun invalidValues_areIgnoredSafely() {
        val modes = listOf(
            mode(1, refreshRate = 60f),
            DisplayRefreshMode(modeId = -1, width = 1080, height = 2400, refreshRate = 120f),
            DisplayRefreshMode(modeId = 2, width = 1080, height = 2400, refreshRate = Float.NaN),
            DisplayRefreshMode(modeId = 3, width = 1080, height = 2400, refreshRate = Float.POSITIVE_INFINITY),
            DisplayRefreshMode(modeId = 4, width = 1080, height = 2400, refreshRate = 0f),
            DisplayRefreshMode(modeId = 5, width = -1080, height = 2400, refreshRate = 120f),
        )
        // 其余全是异常值，没有可用的高刷模式。
        assertNull(selectHighRefreshModeId(modes, currentModeId = 1))
        assertNull(selectHighRefreshModeId(modes, currentModeId = -1))
    }

    @Test
    fun marginalRefreshRates_belowThreshold_areNotApplied() {
        val seventyTwo = listOf(
            mode(1, refreshRate = 60f),
            mode(2, refreshRate = 72f),
        )
        assertNull(selectHighRefreshModeId(seventyTwo, currentModeId = 1))

        val tinyGain = listOf(
            mode(1, refreshRate = 120f),
            mode(2, refreshRate = 123f),
            mode(3, refreshRate = 90f),
        )
        // 123Hz 相对当前 120Hz 增益不足 5Hz，不做无感切换。
        assertNull(selectHighRefreshModeId(tinyGain, currentModeId = 1))
    }

    @Test
    fun sixtyHzScreenWithUnrelatedHighRefreshSize_returnsNull() {
        val modes = listOf(
            mode(1, width = 720, height = 1600, refreshRate = 60f),
            mode(2, width = 1080, height = 2400, refreshRate = 120f),
        )
        assertNull(selectHighRefreshModeId(modes, currentModeId = 1))
    }
}
