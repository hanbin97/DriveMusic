package com.maxrave.simpmusic.ui.screen.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DriveRoomExpiryTest {
    private val now = 1_000_000L
    private val full = now + DRIVE_ROOM_LIFETIME_MS

    @Test
    fun playingKeepsTheRoomAFullLifetimeAhead() {
        assertEquals(full, nextRoomExpiry(now, full - 30_000, playing = true, wasPlaying = true))
        assertNull(nextRoomExpiry(now, full - 29_999, playing = true, wasPlaying = true))
    }

    @Test
    fun stoppingStartsTheCountdownFromThatMoment() {
        assertEquals(full, nextRoomExpiry(now, full - 10_000, playing = false, wasPlaying = true))
        assertNull(nextRoomExpiry(now, full - 10_000, playing = false, wasPlaying = false))
    }

    @Test
    fun anExpiredRoomStaysExpired() {
        assertNull(nextRoomExpiry(now, now, playing = true, wasPlaying = true))
    }
}
