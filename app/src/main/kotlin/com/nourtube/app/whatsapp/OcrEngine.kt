package com.nourtube.app.whatsapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device OCR — pulls the text out of a status **photo** so it can be copied. Uses Tesseract with
 * the Arabic **and** English models (`ara+eng`) bundled in assets, so it reads the mixed AR/EN text
 * common in WhatsApp statuses, fully offline (nothing leaves the phone). ML Kit was not used because
 * its on-device text recognition has no Arabic model.
 *
 * The `.traineddata` files ship in `assets/tessdata/` and are copied once into the app's files dir
 * (Tesseract needs a real filesystem path). Best-effort: returns null if the image can't be read or
 * OCR fails, so the UI can say "couldn't read any text" rather than crash.
 */
object OcrEngine {
    private const val LANGUAGES = "ara+eng"
    private const val MAX_EDGE = 2200 // upscale small crops helps; cap huge ones for speed/memory

    /** Extract text from the image at [uri]; null on failure, blank-trimmed empty means "no text". */
    suspend fun extractText(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val bitmap = decode(context, uri) ?: return@withContext null
        val dataPath = ensureTessData(context) ?: return@withContext null
        val tess = TessBaseAPI()
        try {
            if (!tess.init(dataPath, LANGUAGES)) return@withContext null
            tess.setImage(bitmap)
            tess.utF8Text?.trim()
        } catch (e: Exception) {
            null
        } finally {
            runCatching { tess.recycle() }
            runCatching { bitmap.recycle() }
        }
    }

    private fun decode(context: Context, uri: Uri): Bitmap? = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    /** Copy the bundled `tessdata` into files dir once; return the parent path Tesseract expects. */
    private fun ensureTessData(context: Context): String? = runCatching {
        val base = File(context.filesDir, "tesseract")
        val tessdata = File(base, "tessdata").apply { mkdirs() }
        listOf("eng.traineddata", "ara.traineddata").forEach { name ->
            val out = File(tessdata, name)
            if (!out.exists() || out.length() == 0L) {
                context.assets.open("tessdata/$name").use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
            }
        }
        base.absolutePath
    }.getOrNull()
}
