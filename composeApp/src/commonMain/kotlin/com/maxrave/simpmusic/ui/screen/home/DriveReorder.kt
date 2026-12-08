package com.maxrave.simpmusic.ui.screen.home

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/**
 * Dragging one queue row: the list is reordered on screen while the finger moves, and the queue is
 * told once, when it is lifted. Rows above [locked] stay where they are.
 */
internal class DriveReorder(private val list: LazyListState) {
    var source: List<DriveSong> = emptyList()
    var playingKey: String? = null
    var locked = 0
    var move: (String, String) -> Unit = { _, _ -> }

    private var order by mutableStateOf<List<DriveSong>?>(null)
    var draggedKey by mutableStateOf<String?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set

    val songs: List<DriveSong> get() = order ?: source

    fun start(key: String) {
        order = source
        draggedKey = key
        offset = 0f
    }

    fun drag(amount: Float) {
        offset += amount
        settle()
    }

    /** Swaps the dragged row with a neighbour once its middle has moved onto that neighbour. */
    private fun settle() {
        val key = draggedKey ?: return
        val current = order ?: return
        val rows = list.layoutInfo.visibleItemsInfo
        val row = rows.firstOrNull { it.key == key } ?: return
        val from = current.indexOfFirst { it.key == key }
        val to = if (offset > 0) from + 1 else from - 1
        if (from < 0 || to < locked || to !in current.indices) return
        val other = rows.firstOrNull { it.key == current[to].key } ?: return
        // Until the last swap has been laid out the positions are stale, and would swap straight back.
        if ((other.index > row.index) != (to > from)) return
        val middle = row.offset + row.size / 2 + offset
        if (if (to > from) middle <= other.offset else middle >= other.offset + other.size) return
        order = current.toMutableList().apply { add(to, removeAt(from)) }
        // The list keeps its first visible row in place by key, which would scroll along with a moved row.
        if (row.index == list.firstVisibleItemIndex || other.index == list.firstVisibleItemIndex) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        offset += if (to > from) -other.size.toFloat() else other.size.toFloat()
    }

    /** Scrolls while the dragged row is held against the top or bottom of the screen. */
    suspend fun scrollAtEdge() {
        val info = list.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.key == draggedKey } ?: return
        val top = row.offset + offset
        val step = when {
            top < info.viewportStartOffset + row.size / 2 -> -row.size / 8f
            // The floating navigation covers the end of the viewport.
            top + row.size > info.viewportEndOffset - info.afterContentPadding -> row.size / 8f
            else -> return
        }
        offset += list.scrollBy(step)
        settle()
    }

    fun finish(keep: Boolean) {
        val key = draggedKey ?: return
        val current = order
        draggedKey = null
        offset = 0f
        order = null
        if (!keep || current == null) return
        val to = current.indexOfFirst { it.key == key }
        if (to < 0 || to == source.indexOfFirst { it.key == key }) return
        val after = if (to == 0) playingKey else current[to - 1].key
        if (after != null) move(key, after)
    }
}

@Composable
internal fun rememberDriveReorder(
    songs: List<DriveSong>,
    playingKey: String?,
    locked: Int,
    list: LazyListState,
    move: (String, String) -> Unit,
): DriveReorder {
    val reorder = remember(list) { DriveReorder(list) }
    reorder.source = songs
    reorder.playingKey = playingKey
    reorder.locked = locked
    reorder.move = move
    // The queue changed under the finger, for instance a guest removed a song: drop the drag.
    LaunchedEffect(songs.map { it.key }) { reorder.finish(false) }
    LaunchedEffect(reorder.draggedKey) {
        while (reorder.draggedKey != null) {
            withFrameNanos { }
            reorder.scrollAtEdge()
        }
    }
    return reorder
}
