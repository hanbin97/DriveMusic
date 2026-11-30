package com.maxrave.simpmusic.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.maxrave.domain.data.player.DriveGuestAudio
import com.maxrave.simpmusic.extension.KeepScreenOn
import com.maxrave.simpmusic.ui.icon.MusicNote
import com.maxrave.simpmusic.ui.icon.Pause
import com.maxrave.simpmusic.ui.icon.PlayArrow
import com.maxrave.simpmusic.ui.icon.QueueMusic
import com.maxrave.simpmusic.ui.icon.Search
import com.maxrave.simpmusic.ui.icon.Settings
import com.maxrave.simpmusic.ui.icon.SimpIcons
import com.maxrave.simpmusic.ui.icon.SkipNext
import com.maxrave.simpmusic.ui.icon.SkipPrevious
import com.maxrave.simpmusic.ui.screen.player.content.toAudioQualityLabel
import com.maxrave.simpmusic.viewModel.SharedViewModel
import com.maxrave.simpmusic.viewModel.UIEvent
import org.koin.compose.koinInject

@Composable
internal fun DriveHostScreen(
    innerPadding: PaddingValues,
    openSearch: () -> Unit,
    openSettings: () -> Unit,
    openPlayer: () -> Unit,
    viewModel: SharedViewModel = koinInject(),
) {
    val queue by viewModel.driveQueue.collectAsState()
    val error by viewModel.driveError.collectAsState()
    val nowPlaying by viewModel.nowPlayingState.collectAsState()
    val playback by viewModel.controllerState.collectAsState()
    val timeline by viewModel.timeline.collectAsState()
    val format by viewModel.format.collectAsState(initial = null)
    val mediaItem = nowPlaying?.mediaItem?.takeIf { it.mediaId.isNotEmpty() }
    val playingId = mediaItem?.mediaId
    val formatKey = mediaItem?.customCacheKey?.takeIf(DriveGuestAudio::isKey) ?: playingId
    val currentFormat = format?.takeIf { it.videoId == formatKey }
    val quality = currentFormat.toAudioQualityLabel()
    val pending = if (playingId != null && queue.firstOrNull()?.videoId == playingId) queue.drop(1) else queue
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    if (playback.isPlaying) KeepScreenOn()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(innerPadding).safeDrawingPadding(),
        contentPadding = PaddingValues(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Playmate", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = openSearch) { Icon(SimpIcons.Search, "직접 음악 검색") }
                Column(Modifier.width(86.dp)) {
                    DriveRoomPanel()
                }
                IconButton(onClick = openSettings) { Icon(SimpIcons.Settings, "설정") }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (playback.isPlaying) "현재 재생 중" else if (mediaItem != null) "현재 곡" else "플레이어",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier.fillMaxWidth().then(if (mediaItem != null) Modifier.clickable(onClick = openPlayer) else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(62.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(SimpIcons.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        mediaItem?.metadata?.artworkUri?.let {
                            AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            nowPlaying?.track?.title ?: mediaItem?.metadata?.title ?: "재생 중인 곡 없음",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        mediaItem?.metadata?.artist?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (currentFormat != null && quality != null) {
                            val codec = currentFormat.codecs?.uppercase().orEmpty()
                            val prefix = if (DriveGuestAudio.isKey(formatKey)) "$codec · itag ${currentFormat.itag} · " else ""
                            Text(prefix + quality, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                LinearProgressIndicator(
                    progress = { if (mediaItem != null && timeline.total > 0) (timeline.current.toFloat() / timeline.total).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { viewModel.onUIEvent(UIEvent.Previous) }, enabled = mediaItem != null) {
                        Icon(SimpIcons.SkipPrevious, "이전 또는 처음으로")
                    }
                    FilledIconButton(onClick = { viewModel.onUIEvent(UIEvent.PlayPause) }, enabled = mediaItem != null,
                        modifier = Modifier.size(56.dp)) {
                        Icon(if (playback.isPlaying) SimpIcons.Pause else SimpIcons.PlayArrow, if (playback.isPlaying) "일시정지" else "재생")
                    }
                    IconButton(
                        onClick = { if (queue.isEmpty()) viewModel.onUIEvent(UIEvent.Next) else viewModel.skipDriveRequest() },
                        enabled = queue.isNotEmpty() || playback.isNextAvailable,
                    ) { Icon(SimpIcons.SkipNext, "다음 곡") }
                }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        }
        item {
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("신청곡 목록 (${pending.size})", style = MaterialTheme.typography.titleMedium)
                if (pending.isEmpty()) {
                    Text("대기 중인 신청곡이 없습니다.", style = MaterialTheme.typography.bodySmall)
                }
                pending.take(2).forEachIndexed { index, request ->
                    Text("${index + 1}. ${request.track?.title ?: request.displayTitle ?: "곡 정보 확인 중"}",
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (queue.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("비우기") }
            }
        }
        itemsIndexed(pending.drop(2)) { index, request ->
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("${index + 3}", style = MaterialTheme.typography.labelLarge)
                    Text(request.track?.title ?: request.displayTitle ?: "곡 정보 확인 중", maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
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
