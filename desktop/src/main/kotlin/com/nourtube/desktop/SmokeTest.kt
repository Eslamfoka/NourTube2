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

    // 6. TikTok — trending AND search, with a playable-URL check.
    println("-- tiktok --")
    val ttFeed = TikTok.trending()
    line("TikTok trending", ttFeed.isNotEmpty(), "${ttFeed.size} videos")
    if (ttFeed.isNotEmpty()) {
        val v = ttFeed.first()
        line("  trending item is playable", v.playUrl.startsWith("http"), "@${v.author}  ${v.playUrl.take(60)}…")
    }
    val ttSearch = TikTok.search("football")
    line("TikTok search('football')", ttSearch.isNotEmpty(), "${ttSearch.size} videos")

    // 7. VPN — server fetch (retry, it's an intermittent public API), config validity, OpenVPN install.
    println("-- vpn --")
    var vpn = VpnGate.fetchServers()
    var tries = 1
    while (vpn.isEmpty() && tries < 3) { kotlinx.coroutines.delay(1500); vpn = VpnGate.fetchServers(); tries++ }
    line("VPN Gate servers (tries=$tries)", vpn.isNotEmpty(), "${vpn.size} servers")
    if (vpn.isNotEmpty()) {
        val s = vpn.first()
        val validConfig = s.ovpnConfig.contains("remote ", ignoreCase = true) && s.ovpnConfig.contains("client", ignoreCase = true)
        line("  server .ovpn config valid", validConfig, "${s.country} ${s.hostName} ${"%.1f".format(s.speedMbps)}Mbps")
    }
    val ovpn = VpnController.openvpnPath()
    line("OpenVPN installed on this PC", ovpn != null, ovpn ?: "not found — app will tell the user to install it")

    // 8. Download QUEUE — enqueue 3 real files, watch them go Queued -> Running -> Completed serially.
    println("-- download queue --")
    val base = "https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main"
    DownloadManager.enqueue("queue-1", "$base/update.json")
    DownloadManager.enqueue("queue-2", "$base/update-shared.json")
    DownloadManager.enqueue("queue-3", "$base/update.json")
    line("queue accepted 3 items", DownloadManager.items.size == 3, "${DownloadManager.items.size} items")

    // Poll up to 30s for all to finish. Also confirm serial execution (never >1 Running at once).
    var maxConcurrent = 0
    var waited = 0
    while (waited < 30_000) {
        val running = DownloadManager.items.count { it.status == DownloadStatus.Running }
        if (running > maxConcurrent) maxConcurrent = running
        val done = DownloadManager.items.all {
            it.status == DownloadStatus.Completed || it.status == DownloadStatus.Failed || it.status == DownloadStatus.Cancelled
        }
        if (done) break
        kotlinx.coroutines.delay(300); waited += 300
    }
    DownloadManager.items.forEach { println("     ${it.title}: ${it.status} ${it.progress}% -> ${it.target.name}") }
    val allDone = DownloadManager.items.all { it.status == DownloadStatus.Completed }
    line("all 3 downloads completed", allDone)
    line("ran serially (<=1 at a time)", maxConcurrent <= 1, "max concurrent = $maxConcurrent")
    val filesExist = DownloadManager.items.all { it.target.exists() && it.target.length() > 0 }
    line("files written to disk", filesExist, "in ${MediaFiles.downloads}")
    // Clean up the test files.
    DownloadManager.items.forEach { runCatching { it.target.delete() } }

    println("== done ==")
}
