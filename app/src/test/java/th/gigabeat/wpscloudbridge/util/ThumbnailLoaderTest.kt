package th.gigabeat.wpscloudbridge.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ThumbnailLoaderTest {

    @Test
    fun computeTargetDimensionsPreservesAspectRatioWithoutUpscaling() {
        assertEquals(256 to 128, ThumbnailLoader.computeTargetDimensions(1000, 500, 256))
        assertEquals(128 to 256, ThumbnailLoader.computeTargetDimensions(500, 1000, 256))
        assertEquals(120 to 80, ThumbnailLoader.computeTargetDimensions(120, 80, 256))
        assertEquals(96 to 96, ThumbnailLoader.computeTargetDimensions(0, 0, 96))
    }
}
