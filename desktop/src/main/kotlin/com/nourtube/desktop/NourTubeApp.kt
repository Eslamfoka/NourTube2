package com.nourtube.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private enum class Dest(val label: String, val icon: ImageVector) {
    LiveTv("Live TV", Icons.Filled.LiveTv),
    YouTube("YouTube", Icons.Filled.PlayCircle),
    Library("Library", Icons.Filled.VideoLibrary),
    Browser("Browser", Icons.Filled.Public),
    Settings("Settings", Icons.Filled.Settings),
}

/** The app shell: a side navigation rail (Live TV / Library / Settings) and the content area. */
@Composable
fun NourTubeApp(vlcAvailable: Boolean) {
    val state = remember { NourTubeState() }
    MaterialTheme(colorScheme = darkColorScheme()) {
        var dest by remember { mutableStateOf(Dest.LiveTv) }
        Surface(color = MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail {
                    Spacer(Modifier.height(12.dp))
                    Dest.entries.forEach { d ->
                        NavigationRailItem(
                            selected = dest == d,
                            onClick = { dest = d },
                            icon = { Icon(d.icon, contentDescription = d.label) },
                            label = { Text(d.label) },
                        )
                    }
                }
                Box(Modifier.fillMaxSize().padding(24.dp)) {
                    when (dest) {
                        Dest.LiveTv -> LiveTvScreen(state = state, vlcAvailable = vlcAvailable)
                        Dest.YouTube -> YouTubeScreen(vlcAvailable = vlcAvailable)
                        Dest.Library -> LibraryScreen(state = state, onOpenLiveTv = { dest = Dest.LiveTv })
                        Dest.Browser -> BrowserScreen()
                        Dest.Settings -> SettingsScreen(state = state, vlcAvailable = vlcAvailable)
                    }
                }
            }
        }
    }
}
