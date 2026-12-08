package com.maxrave.simpmusic.ui.screen.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maxrave.domain.data.model.browse.album.Track
import com.maxrave.domain.repository.PlaylistRepository
import com.maxrave.domain.repository.SearchRepository
import com.maxrave.domain.utils.Resource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class DrivePlaylist(val id: String, val title: String, val subtitle: String, val artwork: String?)

internal data class DriveLibraryUi(
    val query: String = "",
    val playlists: List<DrivePlaylist> = emptyList(),
    val selected: DrivePlaylist? = null,
    val tracks: List<DriveSong> = emptyList(),
    val loading: Boolean = false,
    val message: String? = null,
)

private const val FIRST_QUERY = "드라이브"

/** Searches other people's public playlists and keeps the result while the host moves between tabs. */
internal class DriveLibraryViewModel : ViewModel() {
    private val _ui = MutableStateFlow(DriveLibraryUi())
    val ui = _ui.asStateFlow()

    /** The songs behind [DriveLibraryUi.tracks], index for index. */
    var tracks: List<Track> = emptyList()
        private set
    private var job: Job? = null
    private var searched = false

    fun onQuery(query: String) = _ui.update { it.copy(query = query.take(80)) }

    fun searchFirstTime(search: SearchRepository) {
        if (!searched) search(search)
    }

    fun search(search: SearchRepository) {
        searched = true
        val query = _ui.value.query.trim().ifEmpty { FIRST_QUERY }
        load {
            _ui.update { it.copy(playlists = emptyList()) }
            val result = search.getSearchDataPlaylist(query).firstOrNull()
            if (result !is Resource.Success) {
                searched = false
                return@load "플레이리스트를 불러오지 못했습니다. 검색 버튼으로 다시 시도하세요."
            }
            val found = result.data.orEmpty().distinctBy { it.browseId }.map {
                DrivePlaylist(
                    id = it.browseId,
                    title = it.title,
                    subtitle = listOf(it.author, it.itemCount).filter(String::isNotBlank).joinToString(" · "),
                    artwork = it.thumbnails.lastOrNull()?.url,
                )
            }
            _ui.update { it.copy(playlists = found) }
            if (found.isEmpty()) "검색 결과가 없습니다." else null
        }
    }

    fun open(playlist: DrivePlaylist, playlists: PlaylistRepository) {
        tracks = emptyList()
        _ui.update { it.copy(selected = playlist, tracks = emptyList()) }
        load {
            val result = playlists.getPlaylistData(playlist.id, playlist.title)
                .firstOrNull { it is Resource.Success || it is Resource.Error }
            if (result !is Resource.Success) return@load "수록곡을 불러오지 못했습니다. 목록으로 돌아가 다시 시도하세요."
            // Not filtered on isAvailable: the playlist parser sets it to false for every track.
            tracks = result.data?.first?.tracks.orEmpty().filter { it.videoId.isNotBlank() }
            val songs = tracks.map { track ->
                DriveSong(
                    title = track.title,
                    artist = track.artists?.joinToString(", ") { it.name },
                    duration = track.duration,
                    artwork = track.thumbnails?.lastOrNull()?.url,
                )
            }
            _ui.update { it.copy(tracks = songs) }
            if (songs.isEmpty()) "표시할 수 있는 곡이 없습니다." else null
        }
    }

    fun back() {
        job?.cancel()
        tracks = emptyList()
        _ui.update { it.copy(selected = null, tracks = emptyList(), loading = false, message = null) }
    }

    fun notice(message: String) = _ui.update { it.copy(message = message) }

    private fun load(block: suspend () -> String?) {
        job?.cancel()
        _ui.update { it.copy(loading = true, message = null) }
        job = viewModelScope.launch {
            val message = try {
                withTimeoutOrNull(30_000) { block() ?: "" } ?: "응답 시간이 초과되었습니다. 다시 시도하세요."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "불러오지 못했습니다. 인터넷 연결을 확인하세요."
            }
            _ui.update { it.copy(loading = false, message = message.ifEmpty { null }) }
        }
    }
}
