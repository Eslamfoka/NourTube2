package com.nourtube.app.iptv.sample

import android.content.Context
import com.nourtube.app.iptv.IptvCredentials
import com.nourtube.app.iptv.IptvSource

/**
 * Debug builds: the sample catalogue IS available. Signing in with [credentials] (via the
 * "try with sample data" button on the login form) makes every IPTV screen run on bundled fake
 * channels / movies / series and a bundled sample video, so the section can be explored and
 * CI-tested without a portal account. The release twin of this file disables all of it.
 */
object SampleMode {
    const val AVAILABLE = true

    /** Synthetic login recognised by the source factory. Never valid against a real portal. */
    val credentials = IptvCredentials(serverUrl = "sample://local", username = "sample", password = "sample")

    fun isSample(credentials: IptvCredentials): Boolean =
        credentials.serverUrl.startsWith("sample://")

    fun createSource(context: Context): IptvSource? = SampleIptvSource(context.applicationContext)
}
