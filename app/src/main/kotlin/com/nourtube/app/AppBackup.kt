package com.nourtube.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Whole-app backup & restore (Round 8, user request after losing data on a reinstall).
 *
 * Every piece of user data in NourTube — YouTube-side subscriptions/likes/history/playlists/watch
 * later/search history AND the IPTV credentials/favorites/positions/parental settings — lives in
 * Preferences DataStore files under `files/datastore/`. So a complete backup is simply a zip of
 * that directory, written to the shared Downloads folder where it survives uninstalls; restore
 * unpacks it back and the caller restarts the process (DataStore instances cache aggressively, so
 * swapping files under a live process isn't safe — a fresh start reads everything cleanly).
 */
object AppBackup {

    private const val BACKUP_PREFIX = "NourTube-backup-"

    private fun datastoreDir(context: Context): File = File(context.filesDir, "datastore")

    /** Zips all DataStore files into Downloads. Returns the backup's display name. API 29+ (MediaStore). */
    fun backup(context: Context): Result<String> = runCatching {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { "Backup needs Android 10 or newer" }
        val dir = datastoreDir(context)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".preferences_pb") }.orEmpty()
        check(files.isNotEmpty()) { "Nothing to back up yet" }

        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val displayName = "$BACKUP_PREFIX$stamp.zip"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Couldn't create the backup file")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                ZipOutputStream(out).use { zip ->
                    files.forEach { file ->
                        zip.putNextEntry(ZipEntry(file.name))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            } ?: error("Couldn't write the backup file")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        displayName
    }

    /**
     * Restores DataStore files from a backup zip picked by the user. Returns how many files were
     * restored; the CALLER must restart the process afterwards. Only flat `*.preferences_pb`
     * entries are accepted (zip-path-traversal guard — an entry may not name a path).
     */
    fun restore(context: Context, backupUri: Uri): Result<Int> = runCatching {
        val dir = datastoreDir(context).apply { mkdirs() }
        var restored = 0
        context.contentResolver.openInputStream(backupUri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    val safe = !entry.isDirectory &&
                        name.endsWith(".preferences_pb") &&
                        !name.contains('/') && !name.contains('\\') && !name.contains("..")
                    if (safe) {
                        File(dir, name).outputStream().use { zip.copyTo(it) }
                        restored++
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: error("Couldn't open the backup file")
        check(restored > 0) { "That file doesn't look like a NourTube backup" }
        restored
    }
}
