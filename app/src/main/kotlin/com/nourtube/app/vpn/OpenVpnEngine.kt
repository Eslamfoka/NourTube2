package com.nourtube.app.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Coarse VPN connection state for the UI (B6). */
enum class VpnConnectionState { Disconnected, Connecting, Connected, Failed }

/**
 * The pluggable OpenVPN engine (B6). NourTube's [VpnManager] talks only to this interface, so the
 * real ics-openvpn implementation ([IcsOpenVpnEngine]) and the no-op fallback are interchangeable.
 */
interface OpenVpnEngine {
    /**
     * A human-readable reason the engine can't establish a tunnel, or `null` when it can. Non-null
     * keeps the UI honest -- it shows why the VPN isn't active instead of pretending to connect.
     * `null` for [IcsOpenVpnEngine] (a real engine is present).
     */
    val unavailableReason: String?

    /** The live connection state the engine drives (stays Disconnected for the no-op engine). */
    val connectionState: StateFlow<VpnConnectionState>

    fun connect(config: VpnServerConfig)
    fun disconnect()
}

/**
 * Fallback engine used only if a real OpenVPN engine isn't wired: it can't tunnel and says so plainly
 * rather than faking a connection. [IcsOpenVpnEngine] replaces it via [VpnModule]; this is kept as a
 * reference/degradation target.
 */
@Singleton
class UnavailableOpenVpnEngine @Inject constructor() : OpenVpnEngine {
    override val unavailableReason: String =
        "OpenVPN engine not integrated — servers load, but the tunnel needs the native engine bound."

    override val connectionState: StateFlow<VpnConnectionState> =
        MutableStateFlow(VpnConnectionState.Disconnected).asStateFlow()

    override fun connect(config: VpnServerConfig) = Unit
    override fun disconnect() = Unit
}
