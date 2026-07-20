package com.nourtube.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Round 20 in-app update: downloads the new APK from the owner's [RemoteUpdateConfig.downloadUrl]
 * into the app's cache and hands it to the system package installer — so a forced update happens
 * inside the app (with a progress bar) instead of bouncing the user out to a browser.
 *
 * Progress is reported as a 0f..1f fraction (or -1f when the server sends no Content-Length, so the
 * UI can show an indeterminate bar). Everything is best-effort: a failure returns null / false and
 * the caller keeps the blocking dialog up with a retry, never a half-installed state.
 */
object ApkUpdateInstaller {

    /** Downloads [url] to `cacheDir/update/update.apk`, reporting progress. Returns the file or null. */
    suspend fun download(context: Context, url: String, onProgress: (Float) -> Unit): File? =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            // A stale partial from a previous attempt must never be handed to the installer.
            val outFile = File(dir, "update.apk").apply { delete() }
            val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
                ?: return@withContext null
            connection.apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true // GitHub release assets 302 to a CDN
                setRequestProperty("User-Agent", "NourTube-Updater")
            }
            try {
                if (connection.responseCode !in 200..299) return@withContext null
                val total = connection.contentLengthLong
                connection.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var readTotal = 0L
                        onProgress(if (total > 0) 0f else -1f)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            readTotal += read
                            if (total > 0) onProgress((readTotal.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                // A tiny file is an error page (rate limit / wrong URL), not an APK.
                if (outFile.length() < MIN_VALID_APK_BYTES) {
                    outFile.delete()
                    return@withContext null
                }
                outFile
            } catch (e: Exception) {
                runCatching { outFile.delete() }
                null
            } finally {
                connection.disconnect()
            }
        }

    /**
     * Launches the system installer for [apk]. On API 26+ the app must first be allowed to install
     * unknown apps; if it isn't, this opens that Settings screen and returns false (the caller keeps
     * the dialog so the user can retry install after granting).
     */
    fun install(context: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
            )
        }.isSuccess
    }

    private const val MIN_VALID_APK_BYTES = 100_000L
}
