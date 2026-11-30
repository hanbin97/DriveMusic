package com.maxrave.simpmusic.ui.screen.home

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.PaddingValues

@Composable
internal expect fun DriveHostEntry(padding: PaddingValues, openYouTube: () -> Unit, content: @Composable () -> Unit)

@Composable
internal expect fun DriveRoomPanel()
