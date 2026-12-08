package com.maxrave.simpmusic.viewModel

import com.maxrave.domain.data.player.DriveGuestAudio
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DriveGuestAudioTest {
    @Test
    fun prefersPremiumAudioAndFallsBackToOrdinaryAudio() {
        assertEquals(774, DriveGuestAudio.select(setOf(140, 141, 251, 774)))
        assertEquals(141, DriveGuestAudio.select(setOf(140, 141, 251)))
        assertEquals(251, DriveGuestAudio.select(setOf(18, 22, 140, 251)))
        assertEquals(140, DriveGuestAudio.select(setOf(139, 140, 250)))
        assertNull(DriveGuestAudio.select(setOf(18, 22)))
    }

    @Test
    fun hostQueueKeyNeedsOnlyASignIn() {
        val video = "dQw4w9WgXcQ"
        val key = DriveGuestAudio.hostKey(video)
        assertTrue(DriveGuestAudio.isKey(key))
        assertEquals(video, DriveGuestAudio.verifiedVideoId(key, "test-account"))
        assertNull(DriveGuestAudio.verifiedVideoId(key, ""))
    }

    @Test
    fun confirmationIsScopedToRoomAccountAndExpiry() {
        val room = "a".repeat(32)
        val video = "dQw4w9WgXcQ"
        val key = DriveGuestAudio.key(room, video)
        assertTrue(DriveGuestAudio.isKey(key))
        try {
            DriveGuestAudio.confirm(room, "test-account", Long.MAX_VALUE)
            assertEquals(video, DriveGuestAudio.verifiedVideoId(key, "test-account"))
            assertNull(DriveGuestAudio.verifiedVideoId(key, "another-account"))
            assertNull(DriveGuestAudio.verifiedVideoId(DriveGuestAudio.key("b".repeat(32), video), "test-account"))
            DriveGuestAudio.confirm(room, "test-account", 0L)
            assertNull(DriveGuestAudio.verifiedVideoId(key, "test-account"))
            DriveGuestAudio.confirm(room, "test-account", Long.MAX_VALUE)
            DriveGuestAudio.revoke(room)
            assertNull(DriveGuestAudio.verifiedVideoId(key, "test-account"))
        } finally {
            DriveGuestAudio.revoke(room)
        }
    }
}
