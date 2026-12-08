package com.maxrave.simpmusic.viewModel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DriveQueueEditTest {
    private val queue = listOf("a", "b", "c", "d").map { DriveRequest("dQw4w9WgXcQ", null, key = it) }

    private fun List<DriveRequest>?.keys() = this?.joinToString("") { it.key }

    @Test
    fun removesOnlyWaitingEntries() {
        assertEquals("abd", queue.withoutDriveKey("c").keys())
        assertNull(queue.withoutDriveKey("a"))
        assertNull(queue.withoutDriveKey("x"))
    }

    @Test
    fun movesBehindTheNamedEntryAndKeepsTheCurrentOneFirst() {
        assertEquals("adbc", queue.movedDriveKey("d", "a").keys())
        assertEquals("acdb", queue.movedDriveKey("b", "d").keys())
        assertNull(queue.movedDriveKey("a", "c"))
        assertNull(queue.movedDriveKey("b", "b"))
        assertNull(queue.movedDriveKey("b", "x"))
    }
}
