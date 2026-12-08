package com.maxrave.simpmusic.ui.screen.home

internal const val DRIVE_ROOM_LIFETIME_MS = 40 * 60_000L
private const val EXTEND_STEP_MS = 30_000L

/**
 * The expiry to write now, or null to leave the room as it is.
 * Music keeps the room a full lifetime ahead; the countdown starts when it stops.
 */
internal fun nextRoomExpiry(now: Long, expires: Long, playing: Boolean, wasPlaying: Boolean): Long? {
    if (now >= expires || (!playing && !wasPlaying)) return null
    val target = now + DRIVE_ROOM_LIFETIME_MS
    // While playing, write at most every 30 seconds. On stop, write once more so the countdown is exact.
    val minimumGain = if (playing) EXTEND_STEP_MS else 1L
    return target.takeIf { it - expires >= minimumGain }
}
