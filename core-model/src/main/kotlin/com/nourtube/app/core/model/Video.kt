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

/**
 * NourTube2: some sources hand back a raw ISO timestamp ("2026-12-01T10:00:19-08:00") instead of
 * "1 month ago". Show that as a short local date; leave any other text untouched.
 */
fun readableUploadText(raw: String?): String? {
    if (raw.isNullOrBlank()) return raw
    val t = raw.trim()
    if (!Regex("^\\d{4}-\\d{2}-\\d{2}(T.*)?$").matches(t)) return raw
    return runCatching {
        val date = if (t.length > 10) {
            java.time.OffsetDateTime.parse(t).atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDate()
        } else {
            java.time.LocalDate.parse(t)
        }
        date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
    }.getOrDefault(raw)
}
