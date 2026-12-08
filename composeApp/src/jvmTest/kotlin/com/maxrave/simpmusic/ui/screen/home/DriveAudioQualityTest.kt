package com.maxrave.simpmusic.ui.screen.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DriveAudioQualityTest {
    @Test
    fun knownItagsDecideTheTier() {
        assertEquals(DriveAudioQuality.Premium, driveAudioQuality(774, 190_000))
        assertEquals(DriveAudioQuality.Premium, driveAudioQuality(141, null))
        assertEquals(DriveAudioQuality.Normal, driveAudioQuality(251, 110_000))
        assertEquals(DriveAudioQuality.Low, driveAudioQuality(250, 140_000))
    }

    @Test
    fun otherFormatsFallBackToTheBitrate() {
        assertEquals(DriveAudioQuality.Premium, driveAudioQuality(999, 200_000))
        assertEquals(DriveAudioQuality.Normal, driveAudioQuality(999, 128_000))
        assertEquals(DriveAudioQuality.Low, driveAudioQuality(null, 127_999))
        assertNull(driveAudioQuality(999, null))
        assertNull(driveAudioQuality(null, 0))
    }
}
