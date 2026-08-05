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
 * **It never offers the personal build.** That one is the owner's own install. There are two
 * hand-out builds and they suit different people, so the owner's copy shows a chooser for both:
 * *NourTube* (Shared — signs into the owner's TV line by itself) and *NourTube Plus* (bring your
 * own IPTV subscription). A hand-out build shows only its own code, since its user is passing on
 * the thing they were given. Each carries its own `applicationId`, so none of them overwrite each
 * other.
 */
@Composable
fun InstallQrScreen() {
    val context = LocalContext.current
    val editions = remember { editionsFor(com.nourtube.app.BuildAudience.ID) }
    var selected by remember { mutableStateOf(editions.first()) }
    var code by remember { mutableStateOf<Bitmap?>(null) }
    var shareError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selected) {
        code = null
        code = withContext(Dispatchers.Default) { QrCodec.encodeTextToBitmap(selected.url, QR_SIZE_PX) }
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

        if (editions.size > 1) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                editions.forEach { edition ->
                    val active = edition == selected
                    if (active) {
                        Button(onClick = {}, modifier = Modifier.weight(1f)) { Text(edition.label) }
                    } else {
                        OutlinedButton(
                            onClick = { selected = edition },
                            modifier = Modifier.weight(1f),
                        ) { Text(edition.label) }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                selected.blurb,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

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
                        putExtra(Intent.EXTRA_TEXT, "Install ${selected.label}: ${selected.url}")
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
                        putExtra(Intent.EXTRA_TEXT, selected.url)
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
            selected.url,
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

/** One installable edition of the app: what to call it, what it is, and where its APK lives. */
private data class Edition(val label: String, val blurb: String, val url: String)

/**
 * Which editions this build offers.
 *
 * The owner's build offers both hand-out editions, because they suit different people and the owner
 * is the one deciding which to send. A hand-out build offers only itself: its user is passing on the
 * thing they were given, and has no way to support someone else's choice.
 *
 * Neither ever offers `personal` — that is the owner's own install, and the only build that can
 * read the usage dashboard.
 */
private fun editionsFor(audience: String): List<Edition> = when (audience) {
    "plus" -> listOf(PLUS_EDITION)
    "shared" -> listOf(SHARED_EDITION)
    else -> listOf(SHARED_EDITION, PLUS_EDITION)
}

/**
 * `releases/latest/download/` is the part that matters: GitHub resolves it per request, so these
 * URLs are stable for the life of the project. The asset names match what each build's own update
 * config installs, so a phone that arrives through one of these codes then stays current
 * automatically.
 */
private val SHARED_EDITION = Edition(
    label = "NourTube",
    blurb = "Live TV is already signed in — nothing to set up.",
    url = "https://github.com/Eslamfoka/nourtubeapk/releases/latest/download/NourTubeV1-Shared-arm64-v8a.apk",
)

private val PLUS_EDITION = Edition(
    label = "NourTube Plus",
    blurb = "Same app, but you sign in with your own TV subscription.",
    url = "https://github.com/Eslamfoka/nourtubeapk/releases/latest/download/NourTubeV1-Plus-arm64-v8a.apk",
)

/** Generous, because this code gets screenshotted and re-photographed rather than scanned live. */
private const val QR_SIZE_PX = 1080
