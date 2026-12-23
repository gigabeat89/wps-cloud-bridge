package th.gigabeat.wpscloudbridge.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserColumnResizeTest {

    @Test
    fun resizeNameModifiedWidensNameAndShrinksModified() {
        val initial = DetailsColumnWidths()
        val resized = initial.resizeNameModified(
            deltaDp = 30f,
            availableWidthDp = 1100f,
            wide = true,
            fixedOverheadDp = 96f
        )
        assertEquals(120f, resized.modifiedDp, 0.01f)
        assertEquals(initial.typeDp, resized.typeDp, 0.01f)
        assertEquals(initial.sizeDp, resized.sizeDp, 0.01f)
        assertEquals(initial.statusDp, resized.statusDp, 0.01f)
    }

    @Test
    fun resizeNameModifiedRespectsMinNameWidth() {
        val initial = DetailsColumnWidths()
        // Available = 760, fixed = 96, minName = 160 -> budget = 504; current sum = 506 (already tight)
        val resized = initial.resizeNameModified(
            deltaDp = -100f,
            availableWidthDp = 760f,
            wide = true,
            fixedOverheadDp = 96f
        )
        assertEquals(initial.modifiedDp, resized.modifiedDp, 0.01f)
    }

    @Test
    fun pairResizePreservesSumAndClampsWithinBounds() {
        val initial = DetailsColumnWidths()
        val wideResized = initial.resizeModifiedNext(deltaDp = 25f, wide = true)
        assertEquals(initial.modifiedDp + initial.typeDp, wideResized.modifiedDp + wideResized.typeDp, 0.01f)
        assertEquals(175f, wideResized.modifiedDp, 0.01f)
        assertEquals(95f, wideResized.typeDp, 0.01f)

        val extreme = initial.resizeTypeSize(deltaDp = 500f)
        assertEquals(DetailsColumnWidths.MIN_SIZE_DP, extreme.sizeDp, 0.01f)
        assertEquals(initial.typeDp + (initial.sizeDp - DetailsColumnWidths.MIN_SIZE_DP), extreme.typeDp, 0.01f)

        val sizeStatus = initial.resizeSizeStatus(deltaDp = -20f)
        assertEquals(80f, sizeStatus.sizeDp, 0.01f)
        assertEquals(156f, sizeStatus.statusDp, 0.01f)
    }

    @Test
    fun clampedToFitShrinksColumnsProportionallyWhenViewportNarrow() {
        val expanded = DetailsColumnWidths(
            modifiedDp = 250f,
            typeDp = 220f,
            sizeDp = 180f,
            statusDp = 240f
        )
        val fitted = expanded.clampedToFit(availableWidthDp = 720f, wide = false, fixedOverheadDp = 96f)
        val total = fitted.modifiedDp + fitted.sizeDp + fitted.statusDp
        assertTrue(total <= 720f - 96f - DetailsColumnWidths.MIN_NAME_DP + 0.5f)
        assertTrue(fitted.modifiedDp >= DetailsColumnWidths.MIN_MODIFIED_DP)
        assertTrue(fitted.sizeDp >= DetailsColumnWidths.MIN_SIZE_DP)
        assertTrue(fitted.statusDp >= DetailsColumnWidths.MIN_STATUS_DP)
    }
}
