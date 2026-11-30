package com.maxrave.simpmusic.viewModel

import com.maxrave.domain.data.player.GenericMediaItem
import com.maxrave.domain.data.player.PlayerConstants
import com.maxrave.domain.data.player.PlayerError
import kotlin.test.Test
import kotlin.test.assertEquals

class DrivePlaybackEventsTest {
    private val trackId = "dQw4w9WgXcQ"

    @Test
    fun pauseAndBufferingWaitForTheActualEnd() {
        val events = DrivePlaybackEvents(trackId) { trackId }
        events.onIsPlayingChanged(true)
        events.onIsPlayingChanged(false)
        events.onPlaybackStateChanged(PlayerConstants.STATE_BUFFERING)
        events.onPlaybackStateChanged(PlayerConstants.STATE_READY)
        assertEquals(DrivePlaybackEvents.State.Playing, events.state.value)

        events.onPlaybackStateChanged(PlayerConstants.STATE_ENDED)
        assertEquals(DrivePlaybackEvents.State.Ended, events.state.value)
    }

    @Test
    fun stalePlaybackEventsDoNotCompleteTheCurrentRequest() {
        var currentTrackId = "9bZkp7q19f0"
        val events = DrivePlaybackEvents(trackId) { currentTrackId }
        events.onIsPlayingChanged(true)
        events.onPlaybackStateChanged(PlayerConstants.STATE_ENDED)
        assertEquals(DrivePlaybackEvents.State.Starting, events.state.value)

        currentTrackId = trackId
        events.onIsPlayingChanged(true)
        events.onMediaItemTransition(GenericMediaItem.EMPTY, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        assertEquals(DrivePlaybackEvents.State.Replaced, events.state.value)
    }

    @Test
    fun playbackErrorReleasesTheQueueDuringStartAndDuringPlayback() {
        for (alreadyPlaying in listOf(false, true)) {
            val events = DrivePlaybackEvents(trackId) { trackId }
            if (alreadyPlaying) events.onIsPlayingChanged(true)

            events.onPlayerError(PlayerError(1, "test", null))
            assertEquals(DrivePlaybackEvents.State.Failed, events.state.value)
        }
    }
}
