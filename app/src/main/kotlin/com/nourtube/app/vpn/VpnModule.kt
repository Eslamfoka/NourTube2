package com.nourtube.app.vpn

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Binds the VPN engine (B6). Today it resolves to [UnavailableOpenVpnEngine] (honest no-op). To make
 * the VPN functional, implement an ics-openvpn-backed [OpenVpnEngine] and bind that here instead --
 * every other piece ([VpnManager], the browser UI, the server fetch) already works against the
 * interface, so this binding is the only wiring that changes.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class VpnModule {

    @Binds
    abstract fun bindOpenVpnEngine(engine: UnavailableOpenVpnEngine): OpenVpnEngine
}
