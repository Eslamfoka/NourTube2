package com.nourtube.app.player

/** One-off UI events emitted by [PlayerViewModel] for the Composable to react to (e.g. Snackbars). */
sealed class PlayerUiEvent {
    data class Message(val text: String) : PlayerUiEvent()
}
