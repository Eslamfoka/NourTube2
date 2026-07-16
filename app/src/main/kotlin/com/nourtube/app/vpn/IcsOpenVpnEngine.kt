package com.nourtube.app.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import dagger.hilt.android.qualifiers.ApplicationContext
import de.blinkt.openvpn.LaunchVPN
import de.blinkt.openvpn.core.ConfigParser
import de.blinkt.openvpn.core.ConnectionStatus
import de.blinkt.openvpn.core.IOpenVPNServiceInternal
import de.blinkt.openvpn.core.OpenVPNService
import de.blinkt.openvpn.core.ProfileManager
import de.blinkt.openvpn.core.VpnStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.StringReader
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The real OpenVPN engine (B6), backed by the bundled ics-openvpn library (`de.blinkt.openvpn`).
 *
 * - **connect**: parses the server's `.ovpn` config into a [de.blinkt.openvpn.VpnProfile], registers
 *   it in [ProfileManager], then launches ics-openvpn's [LaunchVPN] activity — which handles the
 *   system VpnService-consent dialog and starts `OpenVPNService`.
 * - **disconnect**: binds `OpenVPNService` and calls `stopVPN` over its AIDL interface.
 * - **state**: registers as a [VpnStatus.StateListener] and maps ics-openvpn's [ConnectionStatus]
 *   levels into [VpnConnectionState], exposed via [connectionState] (which [VpnManager] mirrors).
 *
 * NOTE: ics-openvpn's app-level init (notification channels + status listener) is done in
 * `NourTubeApplication`, since the library's own Application class isn't used. Runtime behavior
 * (the consent flow, the foreground service on Android 14) still needs device verification — this
 * wires the engine and compiles against the real API, but no tunnel was established here.
 */
@Singleton
class IcsOpenVpnEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) : OpenVpnEngine, VpnStatus.StateListener {

    // A real engine is present -> the UI shows live status instead of an "unavailable" note.
    override val unavailableReason: String? = null

    private val _connectionState = MutableStateFlow(VpnConnectionState.Disconnected)
    override val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    init {
        VpnStatus.addStateListener(this)
    }

    override fun connect(config: VpnServerConfig) {
        try {
            val parser = ConfigParser()
            parser.parseConfig(StringReader(config.ovpnConfig))
            val profile = parser.convertProfile()
            profile.mName = config.serverName

            val profileManager = ProfileManager.getInstance(context)
            profileManager.addProfile(profile)
            profileManager.saveProfileList(context)

            _connectionState.value = VpnConnectionState.Connecting
            val intent = Intent(context, LaunchVPN::class.java).apply {
                action = Intent.ACTION_MAIN
                putExtra(LaunchVPN.EXTRA_KEY, profile.uuidString)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // A bad/unsupported .ovpn config, etc. -- surface as a failed connection.
            _connectionState.value = VpnConnectionState.Failed
        }
    }

    override fun disconnect() {
        ProfileManager.setConntectedVpnProfileDisconnected(context)
        val intent = Intent(context, OpenVPNService::class.java).setAction(OpenVPNService.START_SERVICE)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val vpnService = IOpenVPNServiceInternal.Stub.asInterface(service)
                runCatching { vpnService?.stopVPN(false) }
                runCatching { context.unbindService(this) }
            }

            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
        _connectionState.value = VpnConnectionState.Disconnected
    }

    // ---- VpnStatus.StateListener ----

    override fun updateState(
        state: String?,
        logmessage: String?,
        localizedResId: Int,
        level: ConnectionStatus?,
        intent: Intent?,
    ) {
        _connectionState.value = when (level) {
            ConnectionStatus.LEVEL_CONNECTED -> VpnConnectionState.Connected
            ConnectionStatus.LEVEL_NOTCONNECTED -> VpnConnectionState.Disconnected
            ConnectionStatus.LEVEL_AUTH_FAILED -> VpnConnectionState.Failed
            else -> VpnConnectionState.Connecting
        }
    }

    override fun setConnectedVPN(uuid: String?) = Unit
}
