package com.nourtube.app.core.model

data class Stream(
    val videoId: String,
    val streamUrl: String,
    val mimeType: String,
    val isAudioOnly: Boolean,
)
