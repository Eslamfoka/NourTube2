package com.nourtube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.awt.Desktop
import java.net.URI

private const val HOMEPAGE = "https://www.lms-elevate-academy.it.com"

/**
 * Browser. Opens the NourTube homepage (and any URL) in the computer's default web browser via
 * [Desktop.browse]. A true in-app embedded browser (Chromium/JCEF) is possible but heavy — it bundles
 * ~150 MB of Chromium and needs on-device testing — so the desktop MVP hands off to the system
 * browser, which is reliable and always up to date.
 */
@Composable
fun BrowserScreen() {
    var url by remember { mutableStateOf(HOMEPAGE) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Browser", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Opens links in your computer's web browser.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://…") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { status = openInBrowser(url) }) { Text("Open") }
            OutlinedButton(onClick = { url = HOMEPAGE; status = openInBrowser(HOMEPAGE) }) {
                Text("Open NourTube homepage")
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/** Launch [raw] in the system browser; returns an error message or null on success. */
private fun openInBrowser(raw: String): String? {
    val target = raw.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
    if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        return "Can't open a browser on this system."
    }
    return runCatching { Desktop.getDesktop().browse(URI(target)); null }
        .getOrElse { "Couldn't open that link." }
}
