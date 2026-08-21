package com.nourtube.app.core.common

/**
 * A failure with something a person can read.
 *
 * [headline] is optional and almost always absent: the bold line a screen shows above [message]
 * only needs overriding when the screen's default would be *wrong*. That happens with network
 * failures — the player's default heading is "This video can't be played", which is false when the
 * video is fine and the app's exit address was refused (see [networkFailureHeadline]). Defaulting
 * to `null` keeps every existing construction, and every existing screen, exactly as it was.
 */
data class AppError(
    val message: String,
    val cause: Throwable? = null,
    val headline: String? = null,
)
