package th.gigabeat.wpscloudbridge.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayRefreshRateHelperTest {

    @Test
    fun prefers120HzOver144HzAnd60HzAtSameResolution() {
        val modes = listOf(
            RefreshModeOption(modeId = 1, width = 2800, height = 1840, refreshRate = 120.00001f),
            RefreshModeOption(modeId = 2, width = 2800, height = 1840, refreshRate = 144.00002f),
            RefreshModeOption(modeId = 3, width = 2800, height = 1840, refreshRate = 60.000004f)
        )
        val picked = DisplayRefreshRateHelper.selectPreferredMode(2800, 1840, modes)
        assertEquals(1, picked?.modeId)
    }

    @Test
    fun fallsBackTo90HzWhen120HzUnavailable() {
        val modes = listOf(
            RefreshModeOption(modeId = 1, width = 1080, height = 2400, refreshRate = 60f),
            RefreshModeOption(modeId = 2, width = 1080, height = 2400, refreshRate = 90f)
        )
        val picked = DisplayRefreshRateHelper.selectPreferredMode(1080, 2400, modes)
        assertEquals(2, picked?.modeId)
    }

    @Test
    fun ignoresDifferentResolutionsAndReturnsNullOn60HzOnlyDisplay() {
        val modes = listOf(
            RefreshModeOption(modeId = 1, width = 2800, height = 1840, refreshRate = 60f),
            RefreshModeOption(modeId = 2, width = 1400, height = 920, refreshRate = 120f)
        )
        assertNull(DisplayRefreshRateHelper.selectPreferredMode(2800, 1840, modes))
    }
}
