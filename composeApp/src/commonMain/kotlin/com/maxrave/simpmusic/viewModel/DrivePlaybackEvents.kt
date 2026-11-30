package com.maxrave.simpmusic.viewModel

import com.maxrave.domain.data.player.GenericMediaItem
import com.maxrave.domain.data.player.PlayerConstants
import com.maxrave.domain.data.player.PlayerError
import com.maxrave.domain.mediaservice.player.MediaPlayerListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class DrivePlaybackEvents(
    private val trackId: String,
    private val currentTrackId: () -> String?,
) : MediaPlayerListener {
    enum class State {
        Starting,
        Playing,
        Ended,
        Failed,
        Replaced,
    }

    private val _state = MutableStateFlow(State.Starting)
    val state = _state.asStateFlow()

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying && currentTrackId() == trackId) {
            _state.compareAndSet(State.Starting, State.Playing)
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == PlayerConstants.STATE_ENDED && currentTrackId() == trackId) {
            _state.compareAndSet(State.Playing, State.Ended)
        }
    }

    override fun onPlayerError(error: PlayerError) {
        if (currentTrackId() == trackId) {
            _state.compareAndSet(State.Starting, State.Failed)
            _state.compareAndSet(State.Playing, State.Failed)
        }
    }

    override fun onMediaItemTransition(mediaItem: GenericMediaItem?, reason: Int) {
        if (mediaItem?.mediaId != trackId) {
            _state.compareAndSet(State.Playing, State.Replaced)
        }
    }
}
