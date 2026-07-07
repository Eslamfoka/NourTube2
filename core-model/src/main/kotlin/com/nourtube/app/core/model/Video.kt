package com.nourtube.app.core.model

data class Video(
    val id: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
    /** Canonical channel URL, e.g. `https://www.youtube.com/channel/UC...` -- see the plan's channel-id convention. */
    val channelId: String? = null,
    val channelAvatarUrl: String? = null,
    /** `null` means unknown (not "zero views"). */
    val viewCount: Long? = null,
    /** Human-readable relative upload time as reported by the source, e.g. "1 month ago". */
    val uploadedText: String? = null,
    /** Epoch millis when the upload date is parseable, else `null`. */
    val uploadedAtMillis: Long? = null,
)
