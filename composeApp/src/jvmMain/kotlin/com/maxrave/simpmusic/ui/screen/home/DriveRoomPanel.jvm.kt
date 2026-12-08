package com.maxrave.simpmusic.ui.screen.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable

@Composable
internal actual fun DriveHostEntry(padding: PaddingValues, openYouTube: () -> Unit, content: @Composable () -> Unit) = content()

@Composable
internal actual fun rememberDriveRoomSummary(): DriveRoomSummary = DriveRoomSummary(open = false, label = "방이 닫혀 있어요")

@Composable
internal actual fun DriveRoomTab(isPlaying: Boolean) {
    DriveQrContent(
        DriveQrUi(roomLabel = "지원하지 않음", qr = null, busy = false, lifetime = null, seats = null,
            message = "참여 방은 Android 호스트에서 열 수 있습니다."),
        create = {}, copyLink = {}, close = {},
    )
}
