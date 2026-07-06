package com.nourtube.app.feature.downloads

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.vip.ui.LockedFeatureGate

@Composable
fun DownloadsScreen(onUpgradeClick: () -> Unit, viewModel: DownloadsViewModel = hiltViewModel()) {
    val unlocked by viewModel.downloadsUnlocked.collectAsStateWithLifecycle()

    Column(modifier = Modifier.padding(16.dp)) {
        Text("Downloads")
        LockedFeatureGate(unlocked = unlocked, onLockedClick = onUpgradeClick) {
            Button(onClick = { /* real download flow lands in a future spec */ }) {
                Text("Download sample video")
            }
        }
    }
}
