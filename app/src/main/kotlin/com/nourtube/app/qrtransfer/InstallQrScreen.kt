package com.nourtube.app.qrtransfer

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The **permanent** install code: one QR anyone can scan to get NourTube.
 *
 * Distinct from everything else in this package, which is about moving a file between two devices
 * that are both present. This code is a fixed poster: screenshot it, send it on WhatsApp, print it
 * and stick it on the fridge. Whoever scans it lands on the current APK.
 *
 * **Why the URL never has to change.** It points at GitHub's `releases/latest/download/<asset>`,
 * which resolves at request time to whatever the newest release holds. Publishing v2.0 next year
 * does not invalidate a code printed today — which is the whole property the owner asked for
 * ("one fixed qr any one can scan to download it"). Encoding a versioned URL would have produced a
 * code that silently rots.
 *
 * **It offers the Shared build, not the personal one**, whichever build is showing this screen.
 * Personal is the owner's install; Shared is the one meant to be handed out, comes pre-configured,
 * and carries its own `applicationId`, so it can sit alongside the owner's copy without either
 * overwriting the other.
 */
@Composable
fun InstallQrScreen() {
    val context = LocalContext.current
    var code by remember { mutableStateOf<Bitmap?>(null) }
    var shareError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        code = withContext(Dispatchers.Default) { QrCodec.encodeTextToBitmap(SHARED_APK_URL, QR_SIZE_PX) }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Share NourTube", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Anyone can scan this with their phone camera to install NourTube. The same code keeps " +
                "working forever — it always points at the newest version, so you never need a new one.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(20.dp))
        Box(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            code?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = "QR code to install NourTube",
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    val bitmap = code ?: return@Button
                    val uri = saveQrForSharing(context, bitmap)
                    if (uri == null) {
                        shareError = "Couldn't prepare the image."
                        return@Button
                    }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TEXT, "Install NourTube: $SHARED_APK_URL")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(Intent.createChooser(send, "Share NourTube")) }
                        .onFailure { shareError = "No app to share with." }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Send code") }

            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, SHARED_APK_URL)
                    }
                    runCatching { context.startActivity(Intent.createChooser(send, "Send link")) }
                        .onFailure { shareError = "No app to share with." }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Send link") }
        }

        shareError?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(20.dp))
        Text(
            SHARED_APK_URL,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "After scanning, the phone downloads the file and asks permission to install from this " +
                "source — that's normal for an app that isn't on Play Store, and only has to be " +
                "allowed once.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Writes [bitmap] into the FileProvider-exposed cache and returns a shareable `content://` URI.
 *
 * A `file://` URI would throw `FileUriExposedException` on Android 7+, and the receiving app can't
 * read our private storage directly — so this goes through the same FileProvider hop the WhatsApp
 * saver already uses. One fixed filename, overwritten each time, so repeated shares don't
 * accumulate.
 */
private fun saveQrForSharing(context: android.content.Context, bitmap: Bitmap): android.net.Uri? = runCatching {
    val dir = File(context.cacheDir, "install-qr").apply { mkdirs() }
    val file = File(dir, "nourtube-install.png")
    file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}.getOrNull()

/**
 * The Shared APK on the owner's public release repo.
 *
 * `releases/latest/download/` is the part that matters: GitHub resolves it per request, so this URL
 * is stable for the life of the project. It is the same asset name the shared build's own update
 * config installs, so a phone that arrives through this code then stays current automatically.
 */
private const val SHARED_APK_URL =
    "https://github.com/Eslamfoka/nourtubeapk/releases/latest/download/NourTubeV1-Shared-arm64-v8a.apk"

/** Generous, because this code gets screenshotted and re-photographed rather than scanned live. */
private const val QR_SIZE_PX = 1080
