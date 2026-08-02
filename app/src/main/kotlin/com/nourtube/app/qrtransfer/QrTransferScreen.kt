package com.nourtube.app.qrtransfer

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Side { Send, Receive }

/**
 * Screen-to-camera transfer: one phone shows animated QR codes, the other reads them with its
 * camera. No network, no pairing, no Bluetooth.
 *
 * Inspired by `decimen-optical-transfer` (MIT); the fountain codec here is an independent Kotlin
 * implementation — see [FountainCode].
 *
 * **The UI is honest about speed rather than hiding it.** This moves on the order of tens of KB per
 * second, so "share my setup" is a second or two and a video is tens of minutes. The file mode warns
 * before someone starts a transfer they'd give up on.
 */
@Composable
fun QrTransferScreen(
    modifier: Modifier = Modifier,
    vm: QrTransferViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var side by remember { mutableStateOf(Side.Send) }
    var mode by remember { mutableStateOf(TransferMode.Setup) }
    val outgoing by vm.outgoing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.consumeMessage()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(vm::prepareFilePayload) }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        SegmentRow(
            options = listOf("Send", "Receive"),
            selectedIndex = if (side == Side.Send) 0 else 1,
            onSelect = {
                side = if (it == 0) Side.Send else Side.Receive
                vm.clearOutgoing()
            },
        )
        Spacer(Modifier.height(12.dp))

        when (side) {
            Side.Receive -> QrReceiverScreen(onComplete = vm::onReceived)
            Side.Send -> {
                val current = outgoing
                if (current != null) {
                    QrSenderScreen(payload = current.bytes, name = current.name, kind = current.kind)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = vm::clearOutgoing, modifier = Modifier.fillMaxWidth()) {
                        Text("Send something else")
                    }
                } else {
                    SegmentRow(
                        options = listOf("My setup", "Any file"),
                        selectedIndex = if (mode == TransferMode.Setup) 0 else 1,
                        onSelect = { mode = if (it == 0) TransferMode.Setup else TransferMode.File },
                    )
                    Spacer(Modifier.height(16.dp))
                    when (mode) {
                        TransferMode.Setup -> SetupPane(busy = busy, onSend = vm::prepareSetupPayload)
                        TransferMode.File -> FilePane(busy = busy, onPick = { filePicker.launch(arrayOf("*/*")) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupPane(busy: Boolean, onSend: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text("Share my NourTube setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Sends your subscription list to another phone with no internet at all — just their " +
                "camera pointed at your screen. It's a few kilobytes, so it takes a second or two.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onSend, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Preparing…" else "Show my setup as QR")
        }
    }
}

@Composable
private fun FilePane(busy: Boolean, onPick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text("Send any file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Works for anything, but it is genuinely slow: this carries roughly tens of kilobytes " +
                "per second, so a photo takes seconds and a video takes many minutes of holding " +
                "both phones still. For big files, Bluetooth or Quick Share is far quicker — this " +
                "is for when those aren't available.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onPick, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Reading…" else "Choose a file")
        }
    }
}

@Composable
private fun SegmentRow(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}
