package com.orange.player.compose

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackTest {
    @Test fun clockHandlesUnpreparedAndLongVideos() {
        assertEquals("00:00", clock(-1))
        assertEquals("00:59", clock(59_999))
        assertEquals("01:00", clock(60_000))
        assertEquals("1:00:00", clock(3_600_000))
        assertEquals("25:03:04", clock(90_184_100))
    }

    @Test fun progressIgnoresUnknownDurationAndClampsSeekOvershoot() {
        assertEquals(0f, progressFraction(500, 0))
        assertEquals(0f, progressFraction(500, -1))
        assertEquals(0f, progressFraction(-100, 500))
        assertEquals(.75f, progressFraction(3000, 4000))
        assertEquals(1f, progressFraction(4010, 4000))
    }
}
