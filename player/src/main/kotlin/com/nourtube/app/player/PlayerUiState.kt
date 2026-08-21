package com.nourtube.app.player

sealed interface PlayerUiState {
    data object Loading : PlayerUiState
    data object Ready : PlayerUiState

    /**
     * [message] is the specific, actionable reason; [headline] is the bold line above it.
     *
     * **[headline] exists because the old fixed one was often a lie.** `PlayerScreen` printed
     * "This video can't be played" over every failure alike — including the one this app was
     * measured failing on, where a device-level VPN's exit address was refused by YouTube and the
     * video itself was entirely fine. Blaming the video sends the user to look for another video,
     * which is the one thing that cannot help. It defaults to the original wording so the many
     * existing call sites that genuinely are about the content keep reading exactly as before.
     */
    data class Error(
        val message: String,
        val headline: String = "This video can't be played",
    ) : PlayerUiState
}
