package com.maxrave.simpmusic.ui.screen.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import com.maxrave.simpmusic.ui.icon.ArrowBackIosNew
import com.maxrave.simpmusic.ui.icon.Home
import com.maxrave.simpmusic.ui.icon.LibraryMusic
import com.maxrave.simpmusic.ui.icon.MusicNote
import com.maxrave.simpmusic.ui.icon.Pause
import com.maxrave.simpmusic.ui.icon.PlayArrow
import com.maxrave.simpmusic.ui.icon.PlaylistAdd
import com.maxrave.simpmusic.ui.icon.Search
import com.maxrave.simpmusic.ui.icon.Settings
import com.maxrave.simpmusic.ui.icon.SimpIcons
import com.maxrave.simpmusic.ui.icon.SkipNext
import com.maxrave.simpmusic.ui.icon.SkipPrevious

internal val DriveDefaultTint = Color(0xFF2F5F7A)
private val DriveBase = Color(0xFF121820)
private val DriveMuted = Color.White.copy(alpha = 0.66f)
private val DriveGold = Color(0xFFFFD36B)

/** Space the floating navigation covers at the bottom of every tab. */
private val DriveNavSpace = 96.dp

internal enum class DriveTab(val label: String) { Home("홈"), Library("라이브러리"), Qr("참여 QR") }

internal data class DriveSong(
    val title: String,
    val artist: String? = null,
    val duration: String? = null,
    val artwork: String? = null,
    /** The queue entry's name; empty outside the queue. */
    val key: String = "",
)

internal data class DriveHomeUi(
    val roomLabel: String,
    val roomOpen: Boolean,
    val title: String?,
    val artist: String?,
    val artwork: Any?,
    val quality: DriveAudioQuality?,
    val progress: Float,
    val isPlaying: Boolean,
    val hasMedia: Boolean,
    val canSkip: Boolean,
    val pending: List<DriveSong>,
    /** The playing entry, when [pending] does not contain it. */
    val playingKey: String?,
    val canClear: Boolean,
    val error: String?,
)

internal class DriveHomeActions(
    val openSettings: () -> Unit,
    val openQr: () -> Unit,
    val openPlayer: () -> Unit,
    val previous: () -> Unit,
    val playPause: () -> Unit,
    val next: () -> Unit,
    val clear: () -> Unit,
    val remove: (key: String) -> Unit,
    val move: (key: String, afterKey: String) -> Unit,
)

@Composable
internal fun DriveBackground(tint: Color, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to tint, 0.46f to lerp(tint, DriveBase, 0.6f), 1f to DriveBase),
        ),
    ) { content() }
}

@Composable
private fun DriveRoomChip(label: String, open: Boolean, onClick: () -> Unit = {}) {
    Row(
        Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.15f)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (open) Color(0xFF35D07F) else Color(0xFF9AA4B2)))
        Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

@Composable
private fun DriveArtwork(model: Any?, modifier: Modifier, onLoaded: ((coil3.Image) -> Unit)? = null) {
    Box(modifier.background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
        Icon(SimpIcons.MusicNote, null, tint = DriveMuted)
        if (model != null) {
            AsyncImage(
                model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                onSuccess = { onLoaded?.invoke(it.result.image) },
            )
        }
    }
}

@Composable
private fun DriveQualityBadge(quality: DriveAudioQuality) {
    val color = when (quality) {
        DriveAudioQuality.Premium -> DriveGold
        DriveAudioQuality.Normal -> Color.White
        DriveAudioQuality.Low -> DriveMuted
    }
    Row(
        Modifier.clip(CircleShape).background(color.copy(alpha = if (quality == DriveAudioQuality.Low) 0.12f else 0.18f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(quality.label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

@Composable
private fun DriveSongRow(
    song: DriveSong,
    modifier: Modifier = Modifier,
    number: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (number != null) {
            Text("$number", Modifier.width(22.dp), style = MaterialTheme.typography.labelMedium, color = DriveMuted,
                textAlign = TextAlign.Center)
        }
        DriveArtwork(song.artwork, Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            song.artist?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = DriveMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        song.duration?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = DriveMuted)
        }
        trailing?.invoke()
    }
}

@Composable
internal fun DriveHomeContent(ui: DriveHomeUi, actions: DriveHomeActions, onArtworkLoaded: (coil3.Image) -> Unit = {}) {
    val listState = rememberLazyListState()
    // The first queue entry cannot move; it is in the list only while nothing from the queue plays yet.
    val locked = if (ui.playingKey == null) 1 else 0
    val reorder = rememberDriveReorder(ui.pending, ui.playingKey, locked, listState, actions.move)
    val pending = reorder.songs
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, top = 12.dp, end = 18.dp, bottom = DriveNavSpace),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DriveRoomChip(ui.roomLabel, ui.roomOpen, actions.openQr)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = actions.openSettings) { Icon(SimpIcons.Settings, "설정", tint = Color.White) }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp)
                    .then(if (ui.hasMedia) Modifier.clickable(onClick = actions.openPlayer) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                DriveArtwork(ui.artwork, Modifier.size(112.dp).clip(RoundedCornerShape(14.dp)), onArtworkLoaded)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(ui.title ?: "재생 중인 곡 없음", style = MaterialTheme.typography.titleLarge, color = Color.White,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    ui.artist?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = DriveMuted, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    ui.quality?.let { DriveQualityBadge(it) }
                }
            }
        }
        item {
            LinearProgressIndicator(
                progress = { ui.progress },
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.22f),
                drawStopIndicator = {},
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = actions.previous, enabled = ui.hasMedia, modifier = Modifier.size(64.dp)) {
                    Icon(SimpIcons.SkipPrevious, "이전 또는 처음으로", Modifier.size(36.dp),
                        tint = if (ui.hasMedia) Color.White else DriveMuted)
                }
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(if (ui.hasMedia) Color.White else DriveMuted)
                        .clickable(enabled = ui.hasMedia, role = Role.Button, onClick = actions.playPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (ui.isPlaying) SimpIcons.Pause else SimpIcons.PlayArrow, if (ui.isPlaying) "일시정지" else "재생",
                        Modifier.size(38.dp), tint = DriveBase)
                }
                IconButton(onClick = actions.next, enabled = ui.canSkip, modifier = Modifier.size(64.dp)) {
                    Icon(SimpIcons.SkipNext, "다음 곡", Modifier.size(36.dp), tint = if (ui.canSkip) Color.White else DriveMuted)
                }
            }
            ui.error?.let {
                Text(it, Modifier.fillMaxWidth().padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFB4AB))
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("신청곡 ${ui.pending.size}", style = MaterialTheme.typography.titleMedium, color = Color.White,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (ui.canClear) TextButton(onClick = actions.clear) { Text("비우기", color = DriveMuted) }
            }
        }
        if (ui.pending.isEmpty()) {
            item {
                Text(
                    "대기 중인 신청곡이 없습니다.",
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.07f)).padding(18.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriveMuted,
                )
            }
        }
        // One card drawn row by row, so a long queue stays lazy.
        itemsIndexed(pending, key = { _, song -> song.key }) { index, song ->
            val top = if (index == 0) 16.dp else 0.dp
            val bottom = if (index == pending.lastIndex) 16.dp else 0.dp
            val dragged = song.key == reorder.draggedKey
            DriveSongRow(
                song,
                (if (dragged) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.offset } else Modifier)
                    .clip(RoundedCornerShape(top, top, bottom, bottom))
                    .background(if (dragged) Color(0xFF3A4757) else Color.White.copy(alpha = 0.08f))
                    .padding(start = 12.dp),
                number = index + 1,
            ) {
                if (index >= locked) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { actions.remove(song.key) }, modifier = Modifier.size(40.dp)) {
                            Text("✕", color = DriveMuted, style = MaterialTheme.typography.titleMedium)
                        }
                        Box(
                            Modifier.size(44.dp).pointerInput(song.key) {
                                detectDragGestures(
                                    onDragStart = { reorder.start(song.key) },
                                    onDragEnd = { reorder.finish(true) },
                                    onDragCancel = { reorder.finish(false) },
                                ) { change, amount ->
                                    change.consume()
                                    reorder.drag(amount.y)
                                }
                            },
                            contentAlignment = Alignment.Center,
                        ) { Text("≡", color = Color.White, style = MaterialTheme.typography.titleLarge) }
                    }
                } else {
                    Spacer(Modifier.width(12.dp))
                }
            }
        }
    }
}

@Composable
internal fun DriveFloatingNav(selected: DriveTab, modifier: Modifier = Modifier, onSelect: (DriveTab) -> Unit) {
    Row(
        modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 480.dp).fillMaxWidth()
            .clip(RoundedCornerShape(30.dp)).background(Color(0xF019222E))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(30.dp)).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DriveTab.entries.forEach { tab ->
            val active = tab == selected
            val color = if (active) Color.White else DriveMuted
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                    .background(if (active) Color.White.copy(alpha = 0.17f) else Color.Transparent)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    when (tab) {
                        DriveTab.Home -> SimpIcons.Home
                        DriveTab.Library -> SimpIcons.LibraryMusic
                        DriveTab.Qr -> DriveQrIcon
                    },
                    null, Modifier.size(22.dp), tint = color,
                )
                Text(tab.label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
            }
        }
    }
}

private val DriveQrIcon: ImageVector by lazy {
    ImageVector.Builder("DriveQr", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M3 3h8v8H3zM5 5v4h4V5zM13 3h8v8h-8zM15 5v4h4V5zM3 13h8v8H3zM5 15v4h4v-4z" +
                "M13 13h2v2h-2zM15 15h2v2h-2zM17 13h2v2h-2zM19 15h2v2h-2zM13 17h2v2h-2zM17 17h4v4h-4zM13 19h2v2h-2z",
        ),
        pathFillType = PathFillType.EvenOdd,
        fill = SolidColor(Color.Black),
    ).build()
}

internal data class DriveQrUi(
    val roomLabel: String,
    val qr: ImageBitmap?,
    val busy: Boolean,
    val lifetime: String?,
    val seats: String?,
    val message: String?,
)

@Composable
internal fun DriveQrContent(ui: DriveQrUi, create: () -> Unit, copyLink: () -> Unit, close: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 22.dp, top = 16.dp, end = 22.dp, bottom = DriveNavSpace),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("참여 QR", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = Color.White,
                fontWeight = FontWeight.Bold)
            DriveRoomChip(ui.roomLabel, ui.qr != null)
        }
        Text("카메라로 찍으면 앱 설치 없이 바로 곡을 신청할 수 있어요.", Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium, color = DriveMuted)
        if (ui.qr != null) {
            Box(Modifier.size(264.dp).clip(RoundedCornerShape(22.dp)).background(Color.White).padding(10.dp)) {
                Image(ui.qr, "참여 QR 코드", Modifier.fillMaxSize())
            }
            ui.lifetime?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White) }
            ui.seats?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = DriveMuted) }
            Button(
                onClick = copyLink,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.15f), contentColor = Color.White),
            ) { Text("참여 링크 복사") }
            TextButton(onClick = close, enabled = !ui.busy) { Text("방 종료", color = Color(0xFFFF9B9B)) }
        } else {
            Spacer(Modifier.height(24.dp))
            if (ui.busy) {
                CircularProgressIndicator(color = Color.White)
                Text("연결 중…", color = DriveMuted)
            } else {
                Button(
                    onClick = create,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = DriveBase),
                ) { Text("방 만들기") }
            }
        }
        ui.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = DriveMuted, textAlign = TextAlign.Center) }
    }
}

/** Shrinks and darkens while pressed, then turns gold with the result until it can be used again. */
@Composable
private fun DriveAddAllButton(result: String?, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f)
    Button(
        onClick = onClick,
        enabled = result == null,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().height(50.dp).graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        colors = ButtonDefaults.buttonColors(
            containerColor = if (pressed) lerp(Color.White, DriveBase, 0.28f) else Color.White,
            contentColor = DriveBase,
            disabledContainerColor = DriveGold,
            disabledContentColor = DriveBase,
        ),
    ) {
        if (result == null) {
            Icon(SimpIcons.PlaylistAdd, null)
            Spacer(Modifier.width(8.dp))
        }
        Text(result ?: "대기열에 모두 추가", fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun DriveLibraryContent(
    ui: DriveLibraryUi,
    onQuery: (String) -> Unit,
    search: () -> Unit,
    open: (DrivePlaylist) -> Unit,
    back: () -> Unit,
    add: (Int) -> Unit,
    addAll: () -> String,
) {
    // What the last "add all" did, shown on the button itself: the list's own message sits below every song.
    var added by remember(ui.selected?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(added) {
        if (added != null) {
            delay(2_000)
            added = null
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, top = 16.dp, end = 18.dp, bottom = DriveNavSpace),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val selected = ui.selected
        if (selected == null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("라이브러리", style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        ui.query, onQuery,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("공개 플레이리스트 검색") },
                        singleLine = true,
                        trailingIcon = { IconButton(onClick = search) { Icon(SimpIcons.Search, "검색") } },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Text("YouTube Music 공개 플레이리스트", style = MaterialTheme.typography.labelLarge, color = DriveMuted)
                }
            }
            itemsIndexed(ui.playlists) { _, playlist ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open(playlist) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    DriveArtwork(playlist.artwork, Modifier.size(58.dp).clip(RoundedCornerShape(10.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(playlist.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (playlist.subtitle.isNotBlank()) {
                            Text(playlist.subtitle, style = MaterialTheme.typography.bodySmall, color = DriveMuted, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = back) { Icon(SimpIcons.ArrowBackIosNew, "목록으로", tint = Color.White) }
                        Column(Modifier.weight(1f)) {
                            Text(selected.title, style = MaterialTheme.typography.titleLarge, color = Color.White,
                                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (selected.subtitle.isNotBlank()) {
                                Text(selected.subtitle, style = MaterialTheme.typography.bodySmall, color = DriveMuted)
                            }
                        }
                    }
                    if (ui.tracks.isNotEmpty()) {
                        DriveAddAllButton(added) { added = addAll() }
                        Text("곡을 누르면 대기열에 추가돼요.", style = MaterialTheme.typography.bodySmall, color = DriveMuted)
                    }
                }
            }
            itemsIndexed(ui.tracks) { index, song ->
                DriveSongRow(song, Modifier.clickable { add(index) }, number = index + 1) {
                    Icon(SimpIcons.PlaylistAdd, "대기열에 추가", tint = DriveMuted)
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (ui.loading) CircularProgressIndicator(color = Color.White)
                ui.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = DriveMuted) }
            }
        }
    }
}
