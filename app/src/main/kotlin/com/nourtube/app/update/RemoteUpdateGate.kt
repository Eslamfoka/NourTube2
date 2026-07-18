package com.nourtube.app.update

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.system.exitProcess

/**
 * The owner-controlled config URL (Round 9). Set this to a plain URL you control that serves the
 * [RemoteUpdateConfig] JSON — e.g. a GitHub raw file (`https://raw.githubusercontent.com/<you>/
 * <repo>/main/nourtube-update.json`) or a file on your website. While it's blank the whole gate is
 * DORMANT (no network call, app always opens) — that's the safe default until you host the JSON.
 *
 * To force-update a shared build: raise `min_version_code` in that JSON above the old build's
 * versionCode (bump the app's `versionCode` in build.gradle.kts on every build you share). To kill
 * a build entirely, set `"kill": true`.
 */
private const val UPDATE_CONFIG_URL = ""

/**
 * Blocks the app on launch with an "Update required" dialog when the owner's [RemoteUpdateConfig]
 * says this install is too old or killed (Round 9). Fails OPEN: a blank [UPDATE_CONFIG_URL], any
 * network/parse failure, or a config that doesn't block simply renders nothing and the app runs
 * normally — so a connectivity problem can never lock the owner out of their own app.
 */
@Composable
fun RemoteUpdateGate() {
    val context = LocalContext.current
    var config by remember { mutableStateOf<RemoteUpdateConfig?>(null) }

    LaunchedEffect(Unit) {
        if (UPDATE_CONFIG_URL.isBlank()) return@LaunchedEffect
        val installedVersion = installedVersionCode(context)
        val fetched = fetchRemoteConfig()
        if (fetched != null && fetched.blocks(installedVersion)) config = fetched
    }

    val blocking = config ?: return
    AlertDialog(
        onDismissRequest = { /* non-dismissable: this is a hard gate */ },
        title = { Text("Update required") },
        text = { Text(blocking.message) },
        confirmButton = {
            if (blocking.downloadUrl.isNotBlank()) {
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(blocking.downloadUrl))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }) { Text("Download") }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                // Refusing the update closes the app.
                (context as? Activity)?.finishAffinity()
                exitProcess(0)
            }) { Text("Exit") }
        },
    )
}

@Suppress("DEPRECATION")
private fun installedVersionCode(context: android.content.Context): Long {
    val info: PackageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
}

private suspend fun fetchRemoteConfig(): RemoteUpdateConfig? = withContext(Dispatchers.IO) {
    val connection = runCatching { URL(UPDATE_CONFIG_URL).openConnection() as HttpURLConnection }.getOrNull()
        ?: return@withContext null
    connection.apply {
        requestMethod = "GET"
        connectTimeout = 8_000
        readTimeout = 8_000
        instanceFollowRedirects = true
    }
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
        parseRemoteUpdateConfig(connection.inputStream.bufferedReader().use { it.readText() })
    } catch (e: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}
