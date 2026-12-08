package com.maxrave.simpmusic.viewModel

import kotlin.random.Random

/** The most songs the Playmate queue holds, the playing one included. */
internal const val MAX_DRIVE_QUEUE = 100

/** Names one queue entry for guests; the same song can be queued twice. */
internal fun newDriveKey(): String = Random.nextBytes(4).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }

/** The queue without [key], or null when that entry is missing or already playing (first). */
internal fun List<DriveRequest>.withoutDriveKey(key: String): List<DriveRequest>? {
    val from = indexOfFirst { it.key == key }
    return if (from < 1) null else filterIndexed { index, _ -> index != from }
}

/** The queue with [key] right after [afterKey], or null when the move is no longer possible. */
internal fun List<DriveRequest>.movedDriveKey(key: String, afterKey: String): List<DriveRequest>? {
    val from = indexOfFirst { it.key == key }
    if (from < 1 || key == afterKey || none { it.key == afterKey }) return null
    val rest = toMutableList()
    val moved = rest.removeAt(from)
    rest.add(rest.indexOfFirst { it.key == afterKey } + 1, moved)
    return rest
}
