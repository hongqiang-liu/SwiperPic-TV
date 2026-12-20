package com.swiperapp.tv.probe

import java.io.File

data class ProbePlaylistItem(
    val assetId: String,
    val file: File,
    val durationMs: Long,
    val fitMode: String,
    val transitionType: String,
    val transitionDurationMs: Long,
)

data class ProbePlaybackTask(
    val taskId: String,
    val name: String,
    val createdAtMs: Long,
    val loop: Boolean,
    val items: List<ProbePlaylistItem>,
)
