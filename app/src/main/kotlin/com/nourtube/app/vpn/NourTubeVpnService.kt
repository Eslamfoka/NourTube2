package com.nourtube.app.vpn

import android.content.Intent
import android.net.VpnService

/**
 * The External Browser's VPN service (B4) — a deliberately inert [VpnService] scaffold.
 *
 * It is registered in the manifest (with `BIND_VPN_SERVICE`) and is the class a real implementation
 * grows into, but on purpose it establishes **no** tunnel: with no upstream server provisioned,
 * calling `Builder().establish()` would capture every packet and route it nowhere, black-holing the
 * device's connectivity. So [onStartCommand] is a safe no-op that stops immediately.
 *
 * **To make the VPN real (the one plug-in point):**
 * 1. Have [VpnManager.endpointFor] return a real `host:port`/config per [VpnCountry].
 * 2. Here in [onStartCommand], build the interface —
 *    `Builder().addAddress(...).addDnsServer(...).addRoute("0.0.0.0", 0).establish()` — open a socket
 *    to that endpoint, and pump packets between the tun fd and the remote server (protect() the
 *    socket so it isn't itself routed through the tun).
 * 3. Start this service from [VpnManager.connect] after the system `VpnService.prepare()` consent
 *    intent returns `RESULT_OK` (mirrors the screen-record consent flow in `NourTubeApp`).
 */
class NourTubeVpnService : VpnService() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // No endpoint configured -> do not establish a tunnel (that would break connectivity). Stop.
        stopSelf()
        return START_NOT_STICKY
    }
}
