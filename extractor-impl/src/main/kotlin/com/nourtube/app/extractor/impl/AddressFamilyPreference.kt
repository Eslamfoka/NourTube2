package com.nourtube.app.extractor.impl

import okhttp3.Dns
import java.net.Inet4Address
import java.net.InetAddress

internal enum class AddressFamily { IPV4, IPV6 }

/**
 * Which kind of address extraction requests leave from, and the way out when YouTube refuses one.
 *
 * **Measured on the owner's phone, 2026-12-15, mobile data, no VPN.** The same `player` request, in
 * the same minute: over IPv4 `"status": "OK"`, over IPv6 `"LOGIN_REQUIRED" / "Sign in to confirm
 * that you're not a bot"`, every time. YouTube judges the *address*, a phone has two, and Android
 * hands out IPv6 first, so every video failed while a working route sat unused.
 *
 * Both families always stay in the list: only their order changes, so a network that has just one
 * of them keeps working. This only orders what DNS returned; it never picks a network or bypasses a
 * VPN. Stream links are not affected: one issued over IPv4 was served over IPv6 as well (HTTP 206).
 */
internal class AddressFamilyPreference(initial: AddressFamily = AddressFamily.IPV4) {

    @Volatile
    var current: AddressFamily = initial
        private set

    /**
     * Prefer the other family from now on. Takes the family the refused request [used], so two
     * requests refused together switch once instead of switching there and back.
     */
    @Synchronized
    fun switchFrom(used: AddressFamily) {
        if (current == used) {
            current = if (used == AddressFamily.IPV4) AddressFamily.IPV6 else AddressFamily.IPV4
        }
    }

    companion object {
        /** Process-wide, like `NewPipe.init` itself. */
        val shared = AddressFamilyPreference()
    }
}

/** [addresses] with those of [first] moved to the front; otherwise in their original order. */
internal fun orderByFamily(addresses: List<InetAddress>, first: AddressFamily): List<InetAddress> =
    addresses.sortedBy { (it is Inet4Address) != (first == AddressFamily.IPV4) }

/**
 * One instance per family, each with its own OkHttp client: OkHttp only reuses a connection between
 * clients whose `Dns` is equal, so after a switch no request can ride an old connection that still
 * leaves from the refused address.
 */
internal class FamilyFirstDns(private val first: AddressFamily) : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        orderByFamily(Dns.SYSTEM.lookup(hostname), first)
}

/** Runs [request]; if YouTube refuses the address ([isAddressRefused]), runs it once from the other. */
internal inline fun <T> retryFromOtherAddress(
    preference: AddressFamilyPreference,
    isAddressRefused: (Throwable) -> Boolean,
    request: () -> Result<T>,
): Result<T> {
    val used = preference.current
    val first = request()
    val error = first.exceptionOrNull() ?: return first
    if (!isAddressRefused(error)) return first
    preference.switchFrom(used)
    return request()
}
