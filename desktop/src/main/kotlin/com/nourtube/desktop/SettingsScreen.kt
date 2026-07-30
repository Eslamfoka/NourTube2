package com.nourtube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Settings — build info, VLC engine status, the IPTV session, and sign-out. */
@Composable
fun SettingsScreen(state: NourTubeState, vlcAvailable: Boolean) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        InfoRow("Build", if (BuildFlavor.isShared) "Shared (handed-out)" else "Personal (owner)")
        InfoRow("Video engine (VLC)", if (vlcAvailable) "Ready" else "Not installed — get it free at videolan.org")
        InfoRow("Signed in", state.credentials?.serverUrl ?: "Not signed in")
        InfoRow("Favourites", state.favorites.size.toString())
        if (state.credentials != null && !BuildFlavor.isShared) {
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = state::logout) { Text("Sign out") }
        }

        Spacer(Modifier.height(4.dp))
        var msg by remember { mutableStateOf<String?>(null) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val file = FileDialogs.save("nourtube-subscription", "NourTube subscription", "json")
                if (file != null) {
                    AppStore.exportTo(state.currentPersisted(), file)
                    msg = "Exported to ${file.name}"
                }
            }) { Text("Export subscription") }
            OutlinedButton(onClick = {
                val file = FileDialogs.open("NourTube subscription", "json")
                if (file != null) {
                    val imported = AppStore.importFrom(file)
                    msg = if (imported != null) {
                        state.importSubscription(imported)
                        "Imported ${imported.favorites.size} favourites" +
                            if (imported.credentials() != null) " and the login" else ""
                    } else "Couldn't read that file."
                }
            }) { Text("Import subscription") }
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }

        Spacer(Modifier.height(8.dp))
        Text(
            "NourTube Desktop 1.1.0 · ${BuildFlavor.FLAVOR}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
