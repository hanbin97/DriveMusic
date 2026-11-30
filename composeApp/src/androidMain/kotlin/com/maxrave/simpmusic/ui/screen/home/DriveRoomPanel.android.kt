package com.maxrave.simpmusic.ui.screen.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.repository.HomeRepository
import com.maxrave.domain.repository.PlaylistRepository
import com.maxrave.domain.repository.SearchRepository
import com.maxrave.simpmusic.ui.icon.Groups
import com.maxrave.simpmusic.ui.icon.CheckCircle
import com.maxrave.simpmusic.ui.icon.MusicNote
import com.maxrave.simpmusic.ui.icon.SimpIcons
import com.maxrave.simpmusic.viewModel.SharedViewModel
import org.koin.compose.koinInject

private val playmateBlue = Color(0xFF245EE7)

internal fun Context.roomPreferences() = getSharedPreferences("drive-room-setup", Context.MODE_PRIVATE)

@Composable
internal actual fun DriveHostEntry(
    padding: PaddingValues,
    openYouTube: () -> Unit,
    content: @Composable () -> Unit,
) {
    val room: DriveRoomViewModel = viewModel()
    val state by room.state.collectAsState()
    val dataStore = koinInject<DataStoreManager>()
    val cookie by dataStore.cookie.collectAsState(initial = null)
    val context = LocalContext.current
    val preferences = context.roomPreferences()
    val credentials = remember(context) { DriveRoomCredentials(context) }
    val search = koinInject<SearchRepository>()
    val home = koinInject<HomeRepository>()
    val playlists = koinInject<PlaylistRepository>()
    val player = koinInject<SharedViewModel>()
    var configured by remember { mutableStateOf(preferences.getBoolean("configured", false)) }
    LaunchedEffect(configured, cookie) {
        if (configured && !cookie.isNullOrBlank()) {
            val host = preferences.getString("host", "").orEmpty()
            val email = preferences.getString("email", "").orEmpty()
            room.open(host, email, null, search, home, playlists, dataStore, player, credentials, automatic = true) {
                player.driveQueue.value.take(12).map { (it.track?.title ?: it.displayTitle ?: "곡 정보 확인 중").take(160) }
            }
        }
    }

    when {
        cookie == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        cookie.isNullOrBlank() || !configured -> Column(
            modifier = Modifier.fillMaxSize().padding(padding).safeDrawingPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(SimpIcons.MusicNote, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Playmate", style = MaterialTheme.typography.headlineMedium)
            if (cookie.isNullOrBlank()) {
                Text("YouTube Music 계정 연결", style = MaterialTheme.typography.titleLarge)
                Text("Premium에 가입된 계정으로 로그인하면 동승자 신청곡을 받을 수 있어요.")
                Button(
                    onClick = openYouTube,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = playmateBlue, contentColor = Color.White),
                ) {
                    Text("YouTube 계정으로 로그인")
                }
            } else {
                Text("Firebase 연결", style = MaterialTheme.typography.titleLarge)
                Text("동승자가 QR로 참여할 수 있도록 호스트 계정을 연결하세요.")
                RoomConnectionForm(room, state) { configured = true }
                TextButton(onClick = openYouTube, enabled = !state.busy) { Text("YouTube 계정 다시 연결") }
            }
        }
        else -> content()
    }

    state.openError?.let { message ->
        AlertDialog(
            onDismissRequest = room::dismissOpenError,
            title = { Text("방을 열 수 없어요") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = room::dismissOpenError) { Text("확인") } },
        )
    }
}

@Composable
internal actual fun DriveRoomPanel() {
    val room: DriveRoomViewModel = viewModel()
    val state by room.state.collectAsState()
    var connect by rememberSaveable { mutableStateOf(false) }
    var showQr by rememberSaveable { mutableStateOf(false) }
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    val link = state.link
    val context = LocalContext.current
    val qr = remember(link) {
        link?.let {
            val matrix = QRCodeWriter().encode(it, BarcodeFormat.QR_CODE, 512, 512)
            val pixels = IntArray(matrix.width * matrix.height) { index ->
                if (matrix[index % matrix.width, index / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
            Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
    Surface(
        onClick = { if (link == null) connect = true else showQr = true },
        modifier = Modifier.fillMaxWidth(),
        color = playmateBlue,
        contentColor = Color.White,
        shape = RoundedCornerShape(20.dp),
        enabled = !state.busy,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (qr == null) {
                Icon(SimpIcons.Groups, null, Modifier.size(30.dp))
            } else {
                Image(qr, "동승자 참여 QR 코드. 누르면 확대됩니다.", Modifier.size(74.dp))
            }
            Text(if (state.busy && link == null) "연결 중…" else if (link == null) "방 만들기" else "참여 QR",
                style = MaterialTheme.typography.labelMedium)
        }
    }
    state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }

    if (connect) {
        Dialog(onDismissRequest = { if (!state.busy) connect = false }) {
            Surface(shape = RoundedCornerShape(24.dp)) {
                Column(
                    Modifier.imePadding().verticalScroll(rememberScrollState()).padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("동승자 참여 방", style = MaterialTheme.typography.titleLarge)
                    RoomConnectionForm(room, state) {
                        connect = false
                    }
                    TextButton(onClick = { connect = false }, enabled = !state.busy) { Text("닫기") }
                }
            }
        }
    }
    if (showQr && link != null && qr != null) {
        AlertDialog(
            onDismissRequest = { showQr = false },
            title = { Text("동승자 참여 QR") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(qr, "동승자 참여 QR 코드", Modifier.size(224.dp))
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("Playmate", link))
                    }) { Text("참여 링크 복사") }
                }
            },
            confirmButton = { TextButton(onClick = { showQr = false }) { Text("닫기") } },
            dismissButton = {
                TextButton(onClick = { showQr = false; confirmClose = true }, enabled = !state.busy) { Text("방 종료") }
            },
        )
    }
    if (confirmClose && link != null) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("방을 종료할까요?") },
            text = { Text("동승자 연결이 끊기고 이 방의 신청곡이 대기열에서 제거됩니다.") },
            confirmButton = { TextButton(onClick = { confirmClose = false; room.close() }) { Text("방 종료") } },
            dismissButton = { TextButton(onClick = { confirmClose = false; showQr = true }) { Text("취소") } },
        )
    }
}

@Composable
private fun RoomConnectionForm(room: DriveRoomViewModel, state: DriveRoomViewModel.RoomState, onConnected: () -> Unit) {
    val context = LocalContext.current
    val preferences = context.roomPreferences()
    val credentials = remember(context) { DriveRoomCredentials(context) }
    val dataStore = koinInject<DataStoreManager>()
    val search = koinInject<SearchRepository>()
    val home = koinInject<HomeRepository>()
    val playlists = koinInject<PlaylistRepository>()
    val player = koinInject<SharedViewModel>()
    val uriHandler = LocalUriHandler.current
    val focus = LocalFocusManager.current
    var host by rememberSaveable { mutableStateOf(preferences.getString("host", "").orEmpty()) }
    var email by rememberSaveable { mutableStateOf(preferences.getString("email", "").orEmpty()) }
    var password by remember { mutableStateOf("") }
    var confirmed by rememberSaveable { mutableStateOf(false) }
    val savedProfile = preferences.getString("refresh", null) != null &&
        host.trim() == preferences.getString("host", null) && email.trim() == preferences.getString("email", null)

    LaunchedEffect(state.link) {
        if (state.link != null) {
            preferences.edit().putString("host", host.trim()).putString("email", email.trim())
                .putBoolean("configured", true).apply()
            onConnected()
        }
    }

    OutlinedTextField(host, { host = it.take(100) }, label = { Text("Firebase Hosting 도메인") },
        placeholder = { Text("project.web.app") }, enabled = !state.busy, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(email, { email = it.take(254) }, label = { Text("Firebase 호스트 이메일") },
        enabled = !state.busy, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(password, { password = it.take(256) }, label = { Text("Firebase 비밀번호") },
        enabled = !state.busy, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
    TextButton(onClick = { uriHandler.openUri("https://www.youtube.com/paid_memberships") }, enabled = !state.busy) {
        Text("YouTube Premium 가입 상태 확인")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = confirmed, onCheckedChange = { confirmed = it }, enabled = !state.busy)
        Text("연결한 YouTube 계정의 Premium 가입이 활성 상태입니다.", style = MaterialTheme.typography.bodyMedium)
    }
    Button(
        onClick = {
            focus.clearFocus()
            room.open(host.trim(), email.trim(), password.ifBlank { null }, search, home, playlists, dataStore, player, credentials) {
                player.driveQueue.value.take(12).map { (it.track?.title ?: it.displayTitle ?: "곡 정보 확인 중").take(160) }
            }
            password = ""
        },
        enabled = !state.busy && confirmed && host.isNotBlank() && email.isNotBlank() && (password.isNotBlank() || savedProfile),
        colors = ButtonDefaults.buttonColors(containerColor = playmateBlue, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (state.busy) "연결 중…" else "연결하고 방 열기") }
}
