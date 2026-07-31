package com.nourtube.app.whatsapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Cloud OCR via **OCR.space** — much stronger on Arabic (including semi-stylized text) than the
 * on-device engine, which is why it's the primary path for the "Extract text" feature. The status
 * photo is sent to OCR.space to be read, so this only runs when the user has chosen cloud OCR; the
 * on-device [OcrEngine] remains the offline fallback.
 *
 * The image is JPEG-compressed under the free tier's ~1 MB limit and sent base64. Best-effort:
 * returns null on any network/parse failure so the caller can fall back to on-device OCR.
 */
object CloudOcr {
    // OCR.space free/demo key. Rate-limited; the owner can swap in a free registered key
    // (ocr.space/ocrapi) for higher limits. Not secret.
    private const val API_KEY = "helloworld"
    private const val ENDPOINT = "https://api.ocr.space/parse/image"
    private const val MAX_BYTES = 1_000_000
    private const val MAX_EDGE = 1500

    suspend fun extractText(context: Context, uri: Uri, language: String = "ara"): String? =
        withContext(Dispatchers.IO) {
            val base64 = compressToBase64(context, uri) ?: return@withContext null
            runCatching {
                val body = buildString {
                    append("apikey=").append(URLEncoder.encode(API_KEY, "UTF-8"))
                    append("&language=").append(URLEncoder.encode(language, "UTF-8"))
                    append("&OCREngine=1") // engine 1 supports Arabic; engine 2 does not
                    append("&isOverlayRequired=false")
                    append("&scale=true")
                    append("&detectOrientation=true")
                    append("&base64Image=").append(URLEncoder.encode("data:image/jpeg;base64,$base64", "UTF-8"))
                }
                val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 20_000
                    readTimeout = 40_000
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
                conn.outputStream.use { it.write(body.toByteArray()) }
                val text = if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    conn.disconnect(); return@runCatching null
                }
                conn.disconnect()
                parse(text)
            }.getOrNull()
        }

    private fun parse(json: String): String? = runCatching {
        val root = JSONObject(json)
        if (root.optBoolean("IsErroredOnProcessing", false)) return null
        val results = root.optJSONArray("ParsedResults") ?: return null
        val sb = StringBuilder()
        for (i in 0 until results.length()) {
            results.optJSONObject(i)?.optString("ParsedText")?.let { sb.append(it) }
        }
        sb.toString().trim().ifBlank { null }
    }.getOrNull()

    private fun compressToBase64(context: Context, uri: Uri): String? {
        val bitmap = decodeScaled(context, uri) ?: return null
        var quality = 80
        while (quality >= 40) {
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            if (bytes.size <= MAX_BYTES) {
                bitmap.recycle()
                return Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
            quality -= 15
        }
        bitmap.recycle()
        return null
    }

    private fun decodeScaled(context: Context, uri: Uri): Bitmap? = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}
