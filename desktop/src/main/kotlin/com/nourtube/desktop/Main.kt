package com.nourtube.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery

/**
 * NourTube Desktop entry point. A Compose Multiplatform (JVM) app — the desktop counterpart to the
 * Android build, sharing its look but running natively on Windows/macOS/Linux. The window title
 * reflects the flavor, exactly like the Android label does.
 */
fun main() {
    // Locate a system libVLC (from an installed VLC) once at startup; the UI adapts if it's missing.
    val vlcAvailable = runCatching { NativeDiscovery().discover() }.getOrDefault(false)
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = if (BuildFlavor.isShared) "NourTube" else "NourTube — Personal",
            state = rememberWindowState(width = 1100.dp, height = 720.dp),
        ) {
            NourTubeApp(vlcAvailable = vlcAvailable)
        }
    }
}
