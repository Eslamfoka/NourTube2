package com.nourtube.app.player

sealed interface PlayerUiState {
    data object Loading : PlayerUiState
    data object Ready : PlayerUiState
    data class Error(val message: String) : PlayerUiState
}
