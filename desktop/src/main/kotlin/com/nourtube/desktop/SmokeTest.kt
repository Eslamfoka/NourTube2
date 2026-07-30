package com.nourtube.desktop

import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Headless smoke test — exercises the real, non-GUI code paths (network + download + bundled data) so
 * they can be verified without launching the window. Run with:  `./gradlew.bat runSmokeTest`
 */
fun main() = runBlocking {
    fun line(label: String, ok: Boolean, detail: String = "") =
        println("${if (ok) "PASS" else "FAIL"}  $label${if (detail.isNotEmpty()) "  — $detail" else ""}")

    println("== NourTube Desktop smoke test ==")

    // 1. Bundled Nour TV account (shared build) decodes + actually logs in.
    val creds = bundledCredentials()
    println("bundled server: ${creds.serverUrl}  user: ${creds.username}")
    val loggedIn = XtreamClient.login(creds)
    line("IPTV bundled account login", loggedIn, if (loggedIn) "auth ok" else "server rejected / unreachable")

    // 2. Live categories fetch (proves the Nour TV browse path).
    val cats = XtreamClient.liveCategories(creds)
    line("IPTV live categories", cats.isNotEmpty(), "${cats.size} categories")
    if (cats.isNotEmpty()) {
        val chans = XtreamClient.liveChannels(creds, cats.first().id)
        line("IPTV channels in '${cats.first().name}'", chans.isNotEmpty(), "${chans.size} channels")
        if (chans.isNotEmpty()) println("     sample stream URL: ${XtreamClient.streamUrl(creds, chans.first().streamId)}")
    }

    // 3. VOD categories (Movies).
    val vod = XtreamClient.vodCategories(creds)
    line("IPTV movie categories", vod.isNotEmpty(), "${vod.size} categories")

    // 4. Bundled YouTube subscriptions.
    val subs = Subscriptions.bundled
    line("bundled subscriptions", subs.isNotEmpty(), "${subs.size} channels")

    // 5. Download engine — fetch a small real file through the same Downloader the queue uses.
    val tmp = File.createTempFile("nourtube-smoke", ".bin")
    val dlOk = Downloader.download("https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main/update.json", tmp) { _, _ -> }
    line("download engine", dlOk && tmp.length() > 0, "${tmp.length()} bytes")
    tmp.delete()

    // 6. TikTok resolver (public — may rate-limit).
    val tt = TikTok.trending()
    line("TikTok feed (best-effort)", tt.isNotEmpty(), "${tt.size} videos")

    // 7. VPN Gate catalog (public).
    val vpn = VpnGate.fetchServers()
    line("VPN Gate servers (best-effort)", vpn.isNotEmpty(), "${vpn.size} servers")

    println("== done ==")
}
