package com.nourtube.app.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Current VPN state surfaced to the UI: whether it's on, and the chosen exit [country]. */
data class VpnStatus(
    val enabled: Boolean = false,
    val country: VpnCountry? = null,
)

/**
 * App-wide VPN control for the External Browser tab (B4). Single source of truth for VPN on/off +
 * selected country, shared across the UI.
 *
 * **Scaffold, by design.** A real "appear in country X" VPN needs actual server endpoints, which
 * this project has none of, so [connect]/[disconnect] only track state — they intentionally do NOT
 * establish a system tunnel (a VpnService with no upstream server would black-hole all traffic and
 * break the app). This is the deliberate, safe foundation the spec asked for: the UI, the country
 * catalog ([VPN_COUNTRIES]), and the [NourTubeVpnService] class are all in place, with one obvious
 * place to plug real endpoints in — see [endpointFor] and [NourTubeVpnService.onStartCommand].
 */
@Singleton
class VpnManager @Inject constructor() {

    private val _status = MutableStateFlow(VpnStatus())
    val status: StateFlow<VpnStatus> = _status.asStateFlow()

    /**
     * Turn the VPN "on" for [country]. Scaffold: records the desired state only. A real
     * implementation would resolve [endpointFor] and start [NourTubeVpnService] to route traffic
     * there (after the system `VpnService.prepare()` consent).
     */
    fun connect(country: VpnCountry) {
        _status.value = VpnStatus(enabled = true, country = country)
    }

    /** Turn the VPN off (keeps the last country selected for convenience). */
    fun disconnect() {
        _status.value = _status.value.copy(enabled = false)
    }

    /**
     * Where a real tunnel to [country] would connect. Returns `null` today (no endpoints provisioned)
     * — **this is the single plug-in point**: return a real `host:port` (or config) per country and
     * wire [NourTubeVpnService] to it to make the VPN live.
     */
    @Suppress("UNUSED_PARAMETER")
    fun endpointFor(country: VpnCountry): String? = null
}
