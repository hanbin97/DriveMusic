package com.maxrave.simpmusic.ui.screen.home

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.PaddingValues

@Composable
internal actual fun DriveHostEntry(padding: PaddingValues, openYouTube: () -> Unit, content: @Composable () -> Unit) = content()

@Composable
internal actual fun DriveRoomPanel() = Unit
