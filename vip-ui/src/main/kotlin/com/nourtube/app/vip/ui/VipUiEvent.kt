package com.nourtube.app.vip.ui

sealed class VipUiEvent {
    data class Message(val text: String) : VipUiEvent()
}
