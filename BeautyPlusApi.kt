package com.lexiaa.music

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * BeautyPlus photo enhancer.
 * Source image is uploaded to pone.rs because Dinonic's endpoint accepts a public image URL.
 * The returned JPEG is saved locally; no result URL is assumed.
 */
object BeautyPlusApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .callTimeout(240, TimeUnit.SECONDS)
        .build()

    suspend fun enhance(
        context: Context,
        source: File,
        onStatus: (String) -> Unit
    ): Triple<File, Uri?, String> = withContext(Dispatchers.IO) {
        val key = BuildConfig.DINONIC_API_KEY.trim()
        if (key.isBlank()) {
            throw IOException("API key Dinonic nggak ikut ke APK ini (build #${BuildConfig.VERSION_CODE}). Pastikan GitHub Secret DINONIC_API_KEY ada di Settings > Secrets and variables > Actions > Repository secrets, jalankan ulang workflow Build APK, lalu pasang APK dari run terbaru.")
        }
        if (!source.isFile || source.length() <= 0L) throw IOException("File foto tidak ditemukan atau kosong.")
        if (source.length() > 20L * 1024 * 1024) throw IOException("Ukuran foto maksimal 20 MB.")

        onStatus("Mengunggah foto sementara…")
        val mime = when (source.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
        val uploadBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "files[]",
                source.name,
                source.asRequestBody(mime.toMediaTypeOrNull())
            )
            .build()
        val uploadReq = Request.Builder()
            .url("https://pone.rs/upload")
            .post(uploadBody)
            .header("Accept", "application/json")
            .build()

        val hostedUrl = client.newCall(uploadReq).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Upload foto gagal: HTTP ${response.code} ${body.take(240)}")
            extractUrl(body) ?: throw IOException("Upload selesai, tetapi URL foto tidak ditemukan pada respons server: ${body.take(300)}")
        }

        onStatus("Memproses foto dengan BeautyPlus AI…")
        val apiUrl = "https://api.dinonic.web.id/tools/beautyplus-hd".toHttpUrl().newBuilder()
            .addQueryParameter("apikey", key)
            .addQueryParameter("url", hostedUrl)
            .addQueryParameter("scene", "ai_hd")
            .build()
        val apiReq = Request.Builder()
            .url(apiUrl)
            .get()
            .header("Accept", "image/*")
            .build()

        val resultBytes = client.newCall(apiReq).execute().use { response ->
            val body = response.body ?: throw IOException("Server BeautyPlus mengirim respons kosong.")
            val contentType = response.header("Content-Type").orEmpty()
            if (!response.isSuccessful) {
                val detail = body.string().take(400)
                throw IOException("BeautyPlus gagal: HTTP ${response.code} ${detail}")
            }
            if (!contentType.lowercase().startsWith("image/")) {
                val detail = body.string().take(400)
                throw IOException("Respons BeautyPlus bukan gambar ($contentType): ${detail}")
            }
            if (body.contentLength() > 30L * 1024 * 1024) throw IOException("Hasil gambar terlalu besar (maksimal 30 MB).")
            body.bytes().also {
                if (it.isEmpty()) throw IOException("Hasil gambar kosong.")
                if (it.size > 30 * 1024 * 1024) throw IOException("Hasil gambar terlalu besar (maksimal 30 MB).")
                if (it.size < 4 || it[0] != 0xFF.toByte() || it[1] != 0xD8.toByte()) {
                    throw IOException("Hasil server bukan JPEG yang valid.")
                }
            }
        }

        onStatus("Menyimpan hasil ke galeri…")
        val outDir = File(context.cacheDir, "beautyplus").also { it.mkdirs() }
        val output = File(outDir, "beautyplus_${System.currentTimeMillis()}.jpg")
        output.writeBytes(resultBytes)
        val (uri, location) = HdFiles.saveToGallery(context, output, "image/jpeg", HdKind.PHOTO)
        Triple(output, uri, location)
    }

    private fun extractUrl(raw: String): String? {
        // pone.rs normally returns JSON. Search recursively first, then fall back to URL extraction.
        fun fromJson(value: Any?, depth: Int = 0): String? {
            if (depth > 8 || value == null) return null
            when (value) {
                is JSONObject -> {
                    val preferred = listOf("url", "download_url", "direct_url", "link", "src")
                    for (key in preferred) {
                        val s = value.optString(key).takeIf { it.startsWith("https://") || it.startsWith("http://") }
                        if (s != null) return s
                    }
                    val keys = value.keys()
                    while (keys.hasNext()) {
                        val found = fromJson(value.opt(keys.next()), depth + 1)
                        if (found != null) return found
                    }
                }
                is JSONArray -> for (i in 0 until value.length()) {
                    val found = fromJson(value.opt(i), depth + 1)
                    if (found != null) return found
                }
                is String -> if (value.startsWith("https://") || value.startsWith("http://")) return value
            }
            return null
        }
        val parsed = runCatching { fromJson(JSONObject(raw)) }.getOrNull()
            ?: runCatching { fromJson(JSONArray(raw)) }.getOrNull()
        if (parsed != null) return parsed
        return Regex("""https?://[^\s"'<>]+""").find(raw)?.value?.trimEnd(',', ')', ']')
    }
}
