package com.nourtube.app.vpn

import javax.inject.Inject
import javax.inject.Singleton

/** Coarse VPN connection state for the UI (B6). */
enum class VpnConnectionState { Disconnected, Connecting, Connected, Failed }

/**
 * The pluggable OpenVPN engine (B6). NourTube's [VpnManager] talks only to this interface, so a real
 * OpenVPN implementation can be dropped in without touching the manager or UI.
 *
 * A real tunnel over the servers the API returns requires the **ics-openvpn** native engine (the
 * same engine the reference Flutter app's `openvpn_flutter` plugin wraps) -- there is no pure-Kotlin
 * OpenVPN. To make the VPN live: add ics-openvpn (its `OpenVPNService`/`VpnProfile`/`ConfigParser`),
 * implement this interface to feed [VpnServerConfig.ovpnConfig] into it and report real progress via
 * callbacks, and bind that implementation in [VpnModule] in place of [UnavailableOpenVpnEngine].
 */
interface OpenVpnEngine {
    /**
     * A human-readable reason the engine can't establish a tunnel, or `null` when it can. Non-null
     * keeps the UI honest -- it shows why the VPN isn't active instead of pretending to connect
     * (per the spec: the VPN UI must not pretend to be active with no real endpoints configured).
     */
    val unavailableReason: String?

    fun connect(config: VpnServerConfig)
    fun disconnect()
}

/**
 * The engine NourTube ships with today: no native OpenVPN engine is bundled, so it can't tunnel and
 * says so plainly rather than faking a connection. Swapping in a real ics-openvpn-backed engine is
 * the single remaining step to make the VPN functional (see [OpenVpnEngine]).
 */
@Singleton
class UnavailableOpenVpnEngine @Inject constructor() : OpenVpnEngine {
    override val unavailableReason: String =
        "OpenVPN engine not integrated yet — servers load, but enabling the tunnel needs the " +
            "ics-openvpn native engine added to the app."

    override fun connect(config: VpnServerConfig) = Unit
    override fun disconnect() = Unit
}
