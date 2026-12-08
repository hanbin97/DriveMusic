package com.maxrave.simpmusic.ui.screen.home

import com.maxrave.domain.data.model.browse.album.Track
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maxrave.domain.data.player.DriveGuestAudio
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.repository.HomeRepository
import com.maxrave.domain.repository.PlaylistRepository
import com.maxrave.domain.repository.SearchRepository
import com.maxrave.domain.repository.StreamRepository
import com.maxrave.domain.utils.MusicVideoType
import com.maxrave.domain.utils.Resource
import com.maxrave.simpmusic.viewModel.DriveRequest
import com.maxrave.simpmusic.viewModel.SharedViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// Marks an enqueue request for a whole playlist; ':' never appears in a video id.
private const val ALL = "all:"

internal class DriveRoomViewModel : ViewModel() {
    private val roomPollIntervalMs = 1_000L

    data class RoomState(
        val link: String? = null,
        val count: Int = 0,
        val busy: Boolean = false,
        val message: String? = null,
        val openError: String? = null,
        val expires: Long = 0,
        val seats: Int = 0,
    )

    private val _state = MutableStateFlow(RoomState())
    val state = _state.asStateFlow()
    private var room: DriveFirebase? = null
    private var triedAutoConnect = false
    private var polling: Job? = null
    private var popular: JSONObject? = null
    // The playlist a guest is paging through, so each page does not load it again.
    private var openPlaylist: Pair<String, List<Track>>? = null
    // Checked audio quality of waiting songs: "premium", "normal" or "unknown".
    private val qualities = mutableMapOf<String, String>()
    private data class SongInfo(val title: String, val artist: String, val duration: String?)
    private val songInfo = linkedMapOf<String, SongInfo>()
    private var stopGuestTracks: (() -> Unit)? = null
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    private val playlistId = Regex("[A-Za-z0-9_-]{2,64}")

    fun open(
        host: String,
        email: String,
        password: String?,
        search: SearchRepository,
        home: HomeRepository,
        playlists: PlaylistRepository,
        streams: StreamRepository,
        dataStore: DataStoreManager,
        player: SharedViewModel,
        credentials: DriveRoomCredentials,
        automatic: Boolean = false,
    ) {
        if (_state.value.busy || room != null || (automatic && triedAutoConnect)) return
        triedAutoConnect = true
        _state.value = RoomState(busy = true)
        viewModelScope.launch {
            try {
                val credential = dataStore.cookie.first()
                if (credential.isBlank()) {
                    _state.value = RoomState(openError = "YouTube Music 계정을 연결한 뒤 다시 시도하세요.")
                    return@launch
                }
                val saved = if (password == null) withContext(Dispatchers.IO) { credentials.load(host, email, credential) } else null
                if (password == null && saved == null) {
                    _state.value = RoomState(openError = if (automatic) null else "저장된 로그인을 사용할 수 없습니다. Firebase 비밀번호로 다시 연결하세요.")
                    return@launch
                }
                val client = DriveFirebase.open(host, email, password, saved)
                withContext(Dispatchers.IO) {
                    runCatching { credentials.save(host, email, credential, client.refreshToken) }
                }
                DriveGuestAudio.confirm(client.audioSessionId, credential, client.expires)
                stopGuestTracks = {
                    DriveGuestAudio.revoke(client.audioSessionId)
                    player.clearDriveGuestRequests(client.audioSessionId)
                }
                room = client
                popular = null
                openPlaylist = null
                qualities.clear()
                songInfo.clear()
                _state.value = RoomState(link = client.link, expires = client.expires)
                polling = launch {
                    val checking = launch { checkQualities(client.audioSessionId, streams, dataStore, player) }
                    try {
                        poll(client, search, home, playlists, dataStore, player) { token ->
                            withContext(Dispatchers.IO) { runCatching { credentials.save(host, email, credential, token) } }
                        }
                    } finally {
                        checking.cancel()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: DriveFirebase.OpenFailure) {
                _state.value = RoomState(openError = error.message)
            } catch (_: Exception) {
                _state.value = RoomState(openError = "방을 열지 못했습니다. 인터넷 연결과 Firebase 설정을 확인하세요.")
            }
        }
    }

    fun dismissOpenError() {
        _state.value = _state.value.copy(openError = null)
    }

    fun close() {
        val client = room ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            polling?.cancelAndJoin()
            stopGuestTracks?.invoke()
            stopGuestTracks = null
            try {
                client.close()
                room = null
                _state.value = RoomState(message = "참여 방을 종료했습니다.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.value = _state.value.copy(busy = false, message = "종료에 실패했습니다. 연결을 확인하고 다시 시도하세요.")
            }
        }
    }

    private suspend fun poll(
        client: DriveFirebase,
        search: SearchRepository,
        home: HomeRepository,
        playlists: PlaylistRepository,
        dataStore: DataStoreManager,
        player: SharedViewModel,
        saveRefreshToken: suspend (String) -> Unit,
    ) {
        var wasPlaying = false
        var extendAfter = 0L
        var savedRefreshToken = client.refreshToken
        val attempted = mutableMapOf<String, JSONObject>()
        var pause = roomPollIntervalMs
        var publishedQueue = emptyList<Triple<String, String, String?>>()
        var endReason = "참여 방이 만료되었습니다."
        while (System.currentTimeMillis() < client.expires) {
            try {
                val credential = dataStore.cookie.first()
                if (!DriveGuestAudio.isConfirmed(client.audioSessionId, credential)) {
                    endReason = "로그인이 바뀌어 참여 방을 종료했습니다. Premium 가입을 다시 확인하세요."
                    break
                }
                val playing = player.controllerState.value.isPlaying
                val now = System.currentTimeMillis()
                val until = nextRoomExpiry(now, client.expires, playing, wasPlaying)
                if (until == null) {
                    wasPlaying = playing
                } else if (now >= extendAfter) {
                    try {
                        client.extend(until)
                        DriveGuestAudio.confirm(client.audioSessionId, credential, until)
                        wasPlaying = playing
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep serving requests; the room just keeps its current expiry for now.
                        extendAfter = now + 30_000
                    }
                }
                val slots = client.read().opt("slots")
                suspend fun publishQueue() {
                    val queue = player.driveQueue.value.take(12).mapIndexed { index, it ->
                        Triple(
                            it.key,
                            (it.track?.title ?: it.displayTitle ?: "곡 정보 확인 중").take(160),
                            queueQuality(it, playing = index == 0, client.audioSessionId, player),
                        )
                    }
                    if (queue != publishedQueue) {
                        client.publishQueue(queue)
                        publishedQueue = queue
                    }
                }
                publishQueue()
                val guests = (0..11).mapNotNull { index ->
                    val slot = when (slots) {
                        is JSONObject -> slots.optJSONObject(index.toString())
                        is JSONArray -> slots.optJSONObject(index)
                        else -> null
                    }
                    slot?.let { index.toString() to it }
                }
                val recent = System.currentTimeMillis() - 75_000
                _state.value = _state.value.copy(
                    count = guests.count { it.second.optLong("seen") >= recent },
                    seats = guests.size,
                    expires = client.expires,
                    message = null,
                )
                val queued = guests.mapNotNull { (slot, guest) ->
                    val request = guest.optJSONObject("request") ?: return@mapNotNull null
                    val seq = request.optInt("seq")
                    if (seq == guest.optJSONObject("reply")?.optInt("seq")) {
                        attempted.remove(slot)
                        null
                    } else {
                        slot to request
                    }
                }.sortedWith(compareBy({ it.second.optLong("at") }, { it.first.toInt() }))
                queued.forEach { (slot, request) ->
                    val seq = request.getInt("seq")
                    val reply = attempted[slot]?.takeIf { it.optInt("seq") == seq }
                        ?: answer(request, search, home, playlists, edit = { kind, value ->
                            val changed = if (kind == "remove") {
                                player.removeDriveRequest(value)
                            } else {
                                player.moveDriveRequest(value.substringBefore(':'), value.substringAfter(':'))
                            }
                            // Published before the reply, so the guest who asked never sees the old order again.
                            publishQueue()
                            response(
                                when {
                                    !changed -> "대기열이 바뀌었습니다. 다시 확인해 주세요."
                                    kind == "remove" -> "대기열에서 뺐습니다."
                                    else -> "순서를 바꿨습니다."
                                },
                            )
                        }) { id ->
                            if (!DriveGuestAudio.isConfirmed(client.audioSessionId, dataStore.cookie.first())) {
                                response("호스트의 로그인 또는 Premium 확인이 만료되었습니다.")
                            } else if (id.startsWith(ALL)) {
                                enqueueAll(id.removePrefix(ALL), client.audioSessionId, playlists, player)
                            } else if (songInfo[id].let {
                                    player.enqueueDriveGuestRequest(client.audioSessionId, id, it?.title, it?.artist, it?.duration)
                                }
                            ) {
                                response("신청곡을 대기열에 추가했습니다.")
                            } else {
                                response("호스트가 현재 신청곡을 받을 수 없습니다.")
                            }
                        }.put("seq", seq).also { attempted[slot] = it }
                    client.reply(slot, reply)
                    attempted.remove(slot)
                }
                if (client.refreshToken != savedRefreshToken) {
                    savedRefreshToken = client.refreshToken
                    saveRefreshToken(savedRefreshToken)
                }
                pause = roomPollIntervalMs
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.value = _state.value.copy(message = "참여 방에 다시 연결하는 중입니다.")
                pause = (pause * 2).coerceAtMost(20_000L)
            }
            delay(pause)
        }
        room = null
        stopGuestTracks?.invoke()
        stopGuestTracks = null
        _state.value = RoomState(message = endReason)
        try {
            client.close()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Server-side expiration already blocks guest access.
        }
    }

    /** The badge guests see: the playing song's actual format, or what the check found for a waiting one. */
    private fun queueQuality(request: DriveRequest, playing: Boolean, room: String, player: SharedViewModel): String? {
        if (playing) {
            val keys = if (request.room == null) {
                // The host's own entry plays under either, depending on whether it is downloaded.
                setOf(request.videoId, DriveGuestAudio.hostKey(request.videoId))
            } else {
                setOf(DriveGuestAudio.key(room, request.videoId))
            }
            val itag = player.format.replayCache.lastOrNull()?.takeIf { it.videoId in keys }?.itag
            if (itag != null) return badge(itag)
        }
        return when (val checked = qualities[checkKey(request)]) {
            null -> "checking"
            "unknown" -> null
            else -> checked
        }
    }

    private fun checkKey(request: DriveRequest) = "${request.room == null}:${request.videoId}"

    private fun badge(itag: Int) = when (driveAudioQuality(itag, null)) {
        DriveAudioQuality.Premium -> "premium"
        DriveAudioQuality.Low -> "low"
        else -> "normal"
    }

    /** Looks up waiting songs one at a time, so the checks never crowd out playback. */
    private suspend fun checkQualities(room: String, streams: StreamRepository, dataStore: DataStoreManager, player: SharedViewModel) {
        while (true) {
            val next = player.driveQueue.value.take(12).drop(1).firstOrNull { checkKey(it) !in qualities }
            if (next != null) {
                qualities[checkKey(next)] = try {
                    withTimeoutOrNull(45_000) { checkQuality(next, room, streams, dataStore) } ?: "unknown"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    "unknown"
                }
            }
            delay(1_000)
        }
    }

    private suspend fun checkQuality(request: DriveRequest, room: String, streams: StreamRepository, dataStore: DataStoreManager): String {
        // The same lookup the queue plays through. A download of the host's keeps its own format instead,
        // but telling the two apart is not worth it for a badge that corrects itself once the song plays.
        val key = DriveGuestAudio.key(room, request.videoId)
        streams.getStream(dataStore, key, isDownloading = false, isVideo = false).firstOrNull() ?: return "unknown"
        return streams.getNewFormat(key).firstOrNull()?.itag?.let(::badge) ?: "unknown"
    }

    private suspend fun answer(
        request: JSONObject,
        search: SearchRepository,
        home: HomeRepository,
        playlists: PlaylistRepository,
        edit: suspend (kind: String, value: String) -> JSONObject,
        enqueue: suspend (String) -> JSONObject,
    ): JSONObject = try {
        withTimeoutOrNull(10_000) {
            when (request.getString("kind")) {
                "search" -> {
                    val query = request.getString("value").trim()
                    if (query.isEmpty()) return@withTimeoutOrNull response("검색어를 입력하세요.")
                    val result = search.getSearchDataSong(query, includeContinuation = false).firstOrNull()
                    if (result !is Resource.Success) {
                        return@withTimeoutOrNull response("검색에 실패했습니다. 잠시 후 다시 시도하세요.")
                    }
                    val songs = result.data.orEmpty()
                    val results = JSONArray()
                    songs.asSequence().filter { it.videoId.matches(videoId) }.take(12).forEach {
                        // The song search lists catalogue tracks, so only a stated video type counts against one.
                        val expected = if (MusicVideoType.isVideoSong(it.videoType)) "normal" else "premium"
                        results.put(song(it.videoId, it.title.orEmpty(), it.artists.orEmpty().joinToString(", ") { a -> a.name }, it.duration, expected))
                    }
                    response(if (results.length() == 0) "검색 결과가 없습니다." else "검색 결과").put("songs", results)
                }
                "playlists" -> findPlaylists(request.getString("value").trim(), search)
                "tracks" -> playlistPage(request.getString("value"), playlists)
                "popular" -> JSONObject((popular ?: charts(home, playlists).also { popular = it }).toString())
                "request" -> enqueue(request.getString("value"))
                "addall" -> enqueue(ALL + request.getString("value"))
                "remove", "move" -> edit(request.getString("kind"), request.getString("value"))
                else -> response("지원하지 않는 요청입니다.")
            }
        } ?: response("응답 시간이 초과되었습니다. 다시 시도하세요.")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        response("곡 정보를 불러오지 못했습니다. 다시 시도하세요.")
    }

    private suspend fun findPlaylists(query: String, search: SearchRepository): JSONObject {
        if (query.isEmpty()) return response("검색어를 입력하세요.")
        val result = search.getSearchDataPlaylist(query).firstOrNull()
        if (result !is Resource.Success) return response("검색에 실패했습니다. 잠시 후 다시 시도하세요.")
        val found = JSONArray()
        result.data.orEmpty().asSequence().filter { it.browseId.matches(playlistId) }.distinctBy { it.browseId }.take(12).forEach {
            val subtitle = listOf(it.author, it.itemCount).filter(String::isNotBlank).joinToString(" · ")
            found.put(JSONObject().put("id", it.browseId).put("title", it.title.take(160)).put("subtitle", subtitle.take(120)))
        }
        return response(if (found.length() == 0) "검색 결과가 없습니다." else "플레이리스트").put("playlists", found)
    }

    /** [value] is "playlistId:offset". Only the playlist's first page of tracks is offered. */
    private suspend fun playlistPage(value: String, playlists: PlaylistRepository): JSONObject {
        val id = value.substringBefore(':')
        val offset = value.substringAfter(':', "0").toIntOrNull() ?: 0
        if (!id.matches(playlistId) || offset < 0) return response("지원하지 않는 요청입니다.")
        val tracks = playlistTracks(id, playlists) ?: return response("수록곡을 불러오지 못했습니다. 다시 시도하세요.")
        val page = JSONArray()
        tracks.drop(offset).take(12).forEach {
            val expected = when {
                MusicVideoType.isAudio(it.videoType) -> "premium"
                MusicVideoType.isVideoSong(it.videoType) -> "normal"
                else -> null
            }
            page.put(song(it.videoId, it.title, it.artists.orEmpty().joinToString(", ") { a -> a.name }, it.duration, expected))
        }
        return response(if (page.length() == 0) "표시할 수 있는 곡이 없습니다." else "수록곡")
            .put("songs", page)
            .put("more", offset + 12 < tracks.size)
    }

    private suspend fun playlistTracks(id: String, playlists: PlaylistRepository): List<Track>? {
        openPlaylist?.takeIf { it.first == id }?.let { return it.second }
        val result = playlists.getPlaylistData(id, "").firstOrNull { it is Resource.Success || it is Resource.Error }
        if (result !is Resource.Success) return null
        // Not filtered on isAvailable: the playlist parser sets it to false for every track.
        return result.data?.first?.tracks.orEmpty().filter { it.videoId.matches(videoId) }.also { openPlaylist = id to it }
    }

    /** Adds a playlist's songs in order until the host's queue is full. */
    private suspend fun enqueueAll(id: String, room: String, playlists: PlaylistRepository, player: SharedViewModel): JSONObject {
        if (!id.matches(playlistId)) return response("지원하지 않는 요청입니다.")
        val tracks = playlistTracks(id, playlists) ?: return response("수록곡을 불러오지 못했습니다. 다시 시도하세요.")
        if (tracks.isEmpty()) return response("추가할 수 있는 곡이 없습니다.")
        var added = 0
        for (track in tracks) {
            val artist = track.artists.orEmpty().joinToString(", ") { it.name }
            if (!player.enqueueDriveGuestRequest(room, track.videoId, track.title.take(160), artist.take(120), track.duration)) break
            added++
        }
        return response(
            when (added) {
                0 -> "대기열이 가득 찼거나 호스트가 신청을 받을 수 없습니다."
                tracks.size -> "${added}곡을 대기열에 추가했습니다."
                else -> "대기열에 자리가 있는 ${added}곡만 추가했습니다."
            },
        )
    }

    private suspend fun charts(home: HomeRepository, playlists: PlaylistRepository): JSONObject {
        val chart = home.getChartData().firstOrNull { it is Resource.Success }?.data
        val artists = JSONArray()
        chart?.artists?.itemArtists?.take(8)?.forEach { artists.put(it.title.take(80)) }
        val playlist = chart?.listChartItem?.firstOrNull()?.playlists?.firstOrNull()
        val tracks = playlist?.let {
            playlists.getPlaylistData(it.id, it.title).firstOrNull { result -> result is Resource.Success }?.data?.first?.tracks
        }.orEmpty()
        val songs = JSONArray()
        tracks.asSequence().filter { it.videoId.matches(videoId) }.take(12).forEach {
            songs.put(song(it.videoId, it.title, it.artists.orEmpty().joinToString(", ") { a -> a.name }, it.duration))
        }
        return response("인기곡과 아티스트").put("songs", songs).put("artists", artists)
    }

    private fun response(message: String) = JSONObject().put("message", message)

    /** [expected] is the quality guessed from the kind of upload, before anything is looked up. */
    private fun song(id: String, title: String, artist: String, duration: String?, expected: String? = null): JSONObject {
        val shortTitle = title.take(160)
        if (shortTitle.isNotBlank()) {
            // Kept for the host's own queue, which guests do not receive.
            songInfo[id] = SongInfo(shortTitle, artist.take(120), duration)
            if (songInfo.size > 200) songInfo.remove(songInfo.keys.first())
        }
        // JSONObject leaves out a null value.
        return JSONObject().put("id", id).put("title", shortTitle).put("artist", artist.take(120)).put("quality", expected)
    }

    override fun onCleared() {
        stopGuestTracks?.invoke()
    }
}
