package com.orange.player.compose

import org.junit.Assert.assertEquals
import org.junit.Test
import com.orange.playerlibrary.ocr.OcrScanRegionView.ScanRegion

class PlaybackTest {
    @Test fun clockHandlesUnpreparedAndLongVideos() {
        assertEquals("00:00", clock(-1))
        assertEquals("00:59", clock(59_999))
        assertEquals("01:00", clock(60_000))
        assertEquals("1:00:00", clock(3_600_000))
        assertEquals("25:03:04", clock(90_184_100))
    }

    @Test fun scanRegionExpandsTinySavedBoundsWithoutCrossingEdges() {
        val tiny = normalizeScanRegion(ScanRegion(.99f, .99f, 1f, 1f))
        assertEquals(.95f, tiny.left, .00001f)
        assertEquals(.95f, tiny.top, .00001f)
        assertEquals(1f, tiny.right, .00001f)
        assertEquals(1f, tiny.bottom, .00001f)
        val origin = normalizeScanRegion(ScanRegion(0f, 0f, .001f, .001f))
        assertEquals(.05f, origin.right, .00001f)
        assertEquals(.05f, origin.bottom, .00001f)
    }

    @Test fun scanRegionPreservesValidBoundsAndResetsCorruptValues() {
        val normal = ScanRegion(.1f, .8f, .9f, 1f)
        assertEquals(normal, normalizeScanRegion(normal))
        assertEquals(ScanRegion.getDefault(), normalizeScanRegion(ScanRegion(Float.NaN, 0f, 1f, 1f)))
        assertEquals(ScanRegion.getDefault(), normalizeScanRegion(ScanRegion(.9f, .8f, .1f, 1f)))
    }

    @Test fun progressIgnoresUnknownDurationAndClampsSeekOvershoot() {
        assertEquals(0f, progressFraction(500, 0))
        assertEquals(0f, progressFraction(500, -1))
        assertEquals(0f, progressFraction(-100, 500))
        assertEquals(.75f, progressFraction(3000, 4000))
        assertEquals(1f, progressFraction(4010, 4000))
    }
}
