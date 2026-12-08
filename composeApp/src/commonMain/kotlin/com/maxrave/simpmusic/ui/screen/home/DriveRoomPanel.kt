package com.maxrave.simpmusic.ui.screen.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable

/** What the home screen shows about the guest room. */
internal data class DriveRoomSummary(val open: Boolean, val label: String, val problem: String? = null)

@Composable
internal expect fun DriveHostEntry(padding: PaddingValues, openYouTube: () -> Unit, content: @Composable () -> Unit)

@Composable
internal expect fun rememberDriveRoomSummary(): DriveRoomSummary

/** The full-screen invite tab. */
@Composable
internal expect fun DriveRoomTab(isPlaying: Boolean)
