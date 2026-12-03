package com.nourtube.app.iptv.sample

import android.content.Context
import com.nourtube.app.iptv.IptvCredentials
import com.nourtube.app.iptv.IptvSource

/**
 * Release builds: the sample catalogue is compiled OUT. There is no sample source, the login
 * form shows no sample button, and the constant-false [AVAILABLE] lets the compiler fold away
 * every sample-mode branch. Release behavior is byte-for-byte the pre-sample-mode behavior.
 */
object SampleMode {
    const val AVAILABLE = false

    val credentials = IptvCredentials(serverUrl = "sample://local", username = "sample", password = "sample")

    fun isSample(credentials: IptvCredentials): Boolean = false

    fun createSource(context: Context): IptvSource? = null
}
