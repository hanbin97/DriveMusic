package com.maxrave.simpmusic.ui.screen.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kmpalette.palette.graphics.Palette
import com.kmpalette.rememberPaletteState
import com.maxrave.domain.data.player.DriveGuestAudio
import com.maxrave.domain.repository.PlaylistRepository
import com.maxrave.domain.repository.SearchRepository
import com.maxrave.simpmusic.expect.ui.PlatformBackHandler
import com.maxrave.simpmusic.expect.ui.toImageBitmap
import com.maxrave.simpmusic.expect.ui.toReadableBitmap
import com.maxrave.simpmusic.extension.KeepScreenOn
import com.maxrave.simpmusic.extension.rememberPaletteColor
import com.maxrave.simpmusic.viewModel.DriveRequest
import com.maxrave.simpmusic.viewModel.MAX_DRIVE_QUEUE
import com.maxrave.simpmusic.viewModel.SharedViewModel
import com.maxrave.simpmusic.viewModel.UIEvent
import org.koin.compose.koinInject

@Composable
internal fun DriveHostScreen(
    openSettings: () -> Unit,
    openPlayer: () -> Unit,
    viewModel: SharedViewModel = koinInject(),
) {
    var tab by rememberSaveable { mutableStateOf(DriveTab.Home) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var artwork by remember { mutableStateOf<ImageBitmap?>(null) }
    val palette = rememberPaletteState()
    LaunchedEffect(artwork) { artwork?.let { palette.generate(it) } }
    val tint = rememberPaletteColor(palette.palette, fallback = DriveDefaultTint) { it.toDriveTint() }

    val queue by viewModel.driveQueue.collectAsState()
    val error by viewModel.driveError.collectAsState()
    val nowPlaying by viewModel.nowPlayingState.collectAsState()
    val playback by viewModel.controllerState.collectAsState()
    val timeline by viewModel.timeline.collectAsState()
    val format by viewModel.format.collectAsState(initial = null)
    val room = rememberDriveRoomSummary()

    if (playback.isPlaying) KeepScreenOn()

    // Registered before the tabs, so an open playlist's own handler takes the back press first.
    PlatformBackHandler(enabled = tab != DriveTab.Home) { tab = DriveTab.Home }

    DriveBackground(tint) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                when (tab) {
                    DriveTab.Home -> {
                        val mediaItem = nowPlaying?.mediaItem?.takeIf { it.mediaId.isNotEmpty() }
                        val playingId = mediaItem?.mediaId
                        val formatKey = mediaItem?.customCacheKey?.takeIf(DriveGuestAudio::isKey) ?: playingId
                        val currentFormat = format?.takeIf { it.videoId == formatKey }
                        val first = queue.firstOrNull()
                        val firstIsPlaying = playingId != null && first?.videoId == playingId
                        val pending = if (firstIsPlaying) queue.drop(1) else queue
                        DriveHomeContent(
                            ui = DriveHomeUi(
                                roomLabel = room.label,
                                roomOpen = room.open,
                                title = nowPlaying?.track?.title ?: mediaItem?.metadata?.title,
                                artist = mediaItem?.metadata?.artist,
                                artwork = mediaItem?.metadata?.artworkUri,
                                quality = currentFormat?.let { driveAudioQuality(it.itag, it.bitrate) },
                                progress = if (mediaItem != null && timeline.total > 0) {
                                    (timeline.current.toFloat() / timeline.total).coerceIn(0f, 1f)
                                } else {
                                    0f
                                },
                                isPlaying = playback.isPlaying,
                                hasMedia = mediaItem != null,
                                canSkip = queue.isNotEmpty() || playback.isNextAvailable,
                                pending = pending.map { it.toDriveSong() },
                                playingKey = first?.key?.takeIf { firstIsPlaying },
                                canClear = queue.isNotEmpty(),
                                error = error ?: room.problem,
                            ),
                            actions = DriveHomeActions(
                                openSettings = openSettings,
                                openQr = { tab = DriveTab.Qr },
                                openPlayer = openPlayer,
                                previous = { viewModel.onUIEvent(UIEvent.Previous) },
                                playPause = { viewModel.onUIEvent(UIEvent.PlayPause) },
                                next = { if (queue.isEmpty()) viewModel.onUIEvent(UIEvent.Next) else viewModel.skipDriveRequest() },
                                clear = { confirmClear = true },
                                remove = { viewModel.removeDriveRequest(it) },
                                move = { key, afterKey -> viewModel.moveDriveRequest(key, afterKey) },
                            ),
                            // A small software copy: palette generation cannot read a hardware bitmap.
                            onArtworkLoaded = { artwork = it.toImageBitmap().toReadableBitmap(64, 64) },
                        )
                    }

                    DriveTab.Library -> DriveLibraryTab(viewModel)

                    DriveTab.Qr -> DriveRoomTab(playback.isPlaying)
                }
                DriveFloatingNav(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("신청곡 목록을 비울까요?") },
        text = { Text("현재 신청곡 재생을 멈추고 대기 중인 곡을 모두 지웁니다.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; viewModel.stopDriveQueue() }) { Text("비우기") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("취소") } },
    )
}

@Composable
private fun DriveLibraryTab(player: SharedViewModel) {
    val library = viewModel { DriveLibraryViewModel() }
    val ui by library.ui.collectAsState()
    val search = koinInject<SearchRepository>()
    val playlists = koinInject<PlaylistRepository>()
    LaunchedEffect(Unit) { library.searchFirstTime(search) }
    PlatformBackHandler(enabled = ui.selected != null) { library.back() }

    fun add(from: Int, count: Int): String {
        val free = (MAX_DRIVE_QUEUE - player.driveQueue.value.size).coerceAtLeast(0)
        val picked = library.tracks.drop(from).take(minOf(count, free))
        picked.forEach { player.playDriveRequest(it.videoId, it) }
        val result = if (picked.isEmpty()) "대기열이 가득 찼습니다." else "${picked.size}곡을 대기열에 추가했어요."
        library.notice(result)
        return result
    }

    DriveLibraryContent(
        ui = ui,
        onQuery = { library.onQuery(it) },
        search = { library.search(search) },
        open = { library.open(it, playlists) },
        back = { library.back() },
        add = { add(it, 1) },
        addAll = { add(0, MAX_DRIVE_QUEUE) },
    )
}

private fun DriveRequest.toDriveSong() = DriveSong(
    key = key,
    title = track?.title ?: displayTitle ?: "곡 정보 확인 중",
    artist = track?.artists?.joinToString(", ") { it.name } ?: displayArtist,
    duration = track?.duration ?: displayDuration,
    artwork = track?.thumbnails?.lastOrNull()?.url ?: "https://i.ytimg.com/vi/$videoId/mqdefault.jpg",
)

/** The artwork's colour, darkened until white text reads on it. */
private fun Palette.toDriveTint(): Color {
    val rgb = listOf(getVibrantColor(0), getMutedColor(0), getDominantColor(0)).firstOrNull { it != 0 }
        ?: return DriveDefaultTint
    var color = Color(rgb)
    while (color.luminance() > 0.12f) color = lerp(color, Color.Black, 0.12f)
    return color
}
