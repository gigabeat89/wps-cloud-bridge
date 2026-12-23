package th.gigabeat.wpscloudbridge.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserZoomTest {
    @Test fun spreadAndPinchFollowTheSameOrder() {
        val levels = listOf(
            FileViewMode.LIST, FileViewMode.DETAILS, FileViewMode.TILES, FileViewMode.GRID,
            FileViewMode.GRID_LARGE, FileViewMode.GRID_EXTRA_LARGE
        )
        val zoom = BrowserZoom(levels.first())
        levels.zipWithNext().forEach { (a, b) ->
            assertTrue(a.iconScale < b.iconScale)
            assertTrue(a.folderCellDp <= b.folderCellDp)
            assertEquals(b, zoom.scale(1.36f))
        }
        levels.asReversed().drop(1).forEach { assertEquals(it, zoom.scale(1f / 1.36f)) }
    }

    @Test fun smallMovementsAccumulateAndDoNotFlickerAtThreshold() {
        val zoom = BrowserZoom(FileViewMode.DETAILS)
        repeat(3) { assertEquals(FileViewMode.DETAILS, zoom.scale(1.06f)) }
        assertEquals(FileViewMode.TILES, zoom.scale(1.06f))
        assertEquals(FileViewMode.TILES, zoom.scale(.95f))
        assertEquals(FileViewMode.DETAILS, zoom.scale(.8f))
    }

    @Test fun longGesturesCanCrossMultipleStepsAndReverseAtTheBounds() {
        val zoom = BrowserZoom(FileViewMode.TILES)
        assertEquals(FileViewMode.GRID_EXTRA_LARGE, zoom.scale(8f))
        assertEquals(FileViewMode.GRID_LARGE, zoom.scale(.75f))
        assertEquals(FileViewMode.LIST, zoom.scale(.01f))
        assertEquals(FileViewMode.DETAILS, zoom.scale(1.3f))
        for (factor in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(FileViewMode.DETAILS, zoom.scale(factor))
        }
    }

    @Test fun originalTopEntryDoesNotDriftBetweenIntermediateLayouts() {
        val anchor = BrowserZoomAnchor(FileViewMode.LIST)
        assertEquals("file-23", anchor.reflow(FileViewMode.TILES, "file-23"))
        assertEquals("file-23", anchor.reflow(FileViewMode.GRID, "file-21"))
        assertEquals("file-23", anchor.reflow(FileViewMode.GRID_LARGE, "file-20"))
        anchor.release()
        assertEquals("dir-5", anchor.reflow(FileViewMode.DETAILS, "dir-5"))
    }
}
