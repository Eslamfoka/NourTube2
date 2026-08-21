import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.File

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}

group = "com.nourtube.desktop"
version = "1.1.0"

repositories {
    google()
    mavenCentral()
    maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    maven("https://jitpack.io") // NewPipeExtractor
    maven("https://jogamp.org/deployment/maven") // JogAmp (JCEF/KCEF native bindings)
}

// personal (owner) vs shared (handed out) — mirrors the Android flavors. Pick with -Pflavor=shared.
val flavor: String = (project.findProperty("flavor") as String?)?.takeIf { it == "shared" } ?: "personal"

// Bake the flavor into a generated Kotlin constant so the app knows which build it is at runtime.
val generateFlavor by tasks.registering {
    val outDir = layout.buildDirectory.dir("generated/flavor")
    outputs.dir(outDir)
    val f = flavor
    doLast {
        val pkgDir = File(outDir.get().asFile, "com/nourtube/desktop")
        pkgDir.mkdirs()
        File(pkgDir, "BuildFlavor.kt").writeText(
            """
            package com.nourtube.desktop

            /** Which build this is — the desktop equivalent of the Android product flavors. */
            object BuildFlavor {
                const val FLAVOR = "$f"
                val isShared: Boolean get() = FLAVOR == "shared"
            }
            """.trimIndent() + "\n",
        )
    }
}


/**
 * The QR-transfer fountain codec is compiled from the ANDROID module's source, not copied.
 *
 * Sender and receiver must derive byte-identical block subsets from a sequence number; if the two
 * implementations drift by a single bit, transfers fail *silently* — the progress bar simply never
 * finishes, with nothing to point at. A duplicated copy of this code would drift eventually. These
 * three files are pure Kotlin with no Android imports (checked), so the desktop build can compile
 * the very same source and the two halves cannot disagree by construction.
 */
val qrCodecSources by tasks.registering(Copy::class) {
    from("../app/src/main/kotlin/com/nourtube/app/qrtransfer") {
        // WifiTransferClient rides along: it is pure java.net + coroutines, and the URL guard it
        // carries is a security boundary that must behave identically on both platforms.
        include("FountainCode.kt", "FountainDecoder.kt", "FrameFormat.kt", "WifiTransferClient.kt")
    }
    into(layout.buildDirectory.dir("generated/qrcodec/com/nourtube/app/qrtransfer"))
}

kotlin {
    jvmToolchain(17)
    sourceSets["main"].kotlin.srcDir(generateFlavor)
    sourceSets["main"].kotlin.srcDir(qrCodecSources)
}

// Headless smoke test of the non-GUI code paths (network, download, bundled data). See SmokeTest.kt.
tasks.register<JavaExec>("runSmokeTest") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.SmokeTestKt")
    classpath = sourceSets["main"].runtimeClasspath
    // Force the shared flavor's bundled account for the login test.
    systemProperty("nourtube.flavor", "shared")
}

// Diagnostic: real YouTube extraction, full exception chain. See ExtractDiagTest.kt.
tasks.register<JavaExec>("runExtractDiag") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.ExtractDiagTestKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Diagnostic: why YouTube playback fails under a device-level VPN. See VpnRoutingDiag.kt.
tasks.register<JavaExec>("runVpnRoutingDiag") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.VpnRoutingDiagKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Headless end-to-end test of the Wi-Fi fast path: real server, real client, real socket.
tasks.register<JavaExec>("runWifiTest") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.WifiTransferTestKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Headless test of the real VPN connect flow (needs NOURTUBE_OPENVPN pointing at openvpn.exe).
tasks.register<JavaExec>("runVpnTest") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.VpnConnectTestKt")
    classpath = sourceSets["main"].runtimeClasspath
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
    // YouTube search/extraction — the same library the Android app uses.
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.3")
    // IPTV playback via the same libVLC engine the Android app uses, through desktop bindings.
    implementation("uk.co.caprica:vlcj:4.8.3")
    // Embedded Chromium browser (JCEF wrapper) — downloads the CEF native bundle on first run.
    implementation("dev.datlag:kcef:2024.04.20.4")
    // QR transfer: ZXing is pure Java, so the exact same encoder the phone uses runs here too.
    implementation("com.google.zxing:core:3.5.3")
    // Webcam capture for RECEIVING on the PC. Pure Java with bundled native drivers, no OpenCV --
    // JavaCV would have added ~100MB to a distributable that is already large.
    implementation("com.github.sarxos:webcam-capture:0.3.12")
}

compose.desktop {
    application {
        mainClass = "com.nourtube.desktop.MainKt"
        // The embedded Chromium browser (JCEF) reaches into java.desktop internals; open them up.
        jvmArgs += listOf(
            "--add-opens=java.base/java.lang=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-opens=java.desktop/java.awt.peer=ALL-UNNAMED",
        )
        nativeDistributions {
            // Bundle libVLC's native runtime (vlc-runtime/windows/vlc) so users need no VLC install —
            // the desktop app ships the same engine as the phone. Files under windows/ land next to
            // the app; found at runtime via compose.application.resources.dir (see Main.kt).
            appResourcesRootDir.set(project.layout.projectDirectory.dir("vlc-runtime"))
            // Msi = installer; the portable no-install build is `createDistributable` (an app image).
            targetFormats(TargetFormat.Msi)
            packageName = if (flavor == "shared") "NourTube" else "NourTube Personal"
            packageVersion = "1.1.0"
            description = "NourTube Desktop"
            vendor = "NourTube"
        }
    }
}
