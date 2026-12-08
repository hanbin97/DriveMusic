package com.maxrave.simpmusic.ui.screen.home

/** What the host sees instead of codec and bitrate numbers. */
internal enum class DriveAudioQuality(val label: String) {
    Premium("Premium 고음질"),
    Normal("일반 음질"),
    Low("저음질"),
}

/**
 * YouTube's itag names the quality tier exactly, while the reported bitrate wanders from song to song
 * (itag 251 can dip under 128 kbps), so the bitrate only decides for formats not listed here.
 */
internal fun driveAudioQuality(itag: Int?, bitrate: Int?): DriveAudioQuality? =
    when (itag) {
        774, 141 -> DriveAudioQuality.Premium
        251, 140 -> DriveAudioQuality.Normal
        249, 250, 139, 599, 600 -> DriveAudioQuality.Low
        else -> when {
            bitrate == null || bitrate <= 0 -> null
            bitrate >= 200_000 -> DriveAudioQuality.Premium
            bitrate >= 128_000 -> DriveAudioQuality.Normal
            else -> DriveAudioQuality.Low
        }
    }
