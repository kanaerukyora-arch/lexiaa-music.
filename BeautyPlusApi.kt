package com.lexiaa.music

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** API foto BeautyPlus dan Remini. Foto diunggah sementara ke Pone.rs karena kedua endpoint menerima URL publik. */
object BeautyPlusApi {
    private const val ENDPOINT = "https://api.dinonic.web.id/tools/beautyplus-hd"
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .callTimeout(240, TimeUnit.SECONDS)
        .build()

    internal fun requireKey(): String {
        val key = BuildConfig.DINONIC_API_KEY.trim()
        if (key.isBlank()) throw IOException("API key Dinonic belum tersedia di APK ini. Periksa GitHub Secret DINONIC_API_KEY lalu jalankan ulang Build APK.")
        return key
    }

    internal suspend fun uploadImage(source: File, onStatus: (String) -> Unit): String {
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
            .addFormDataPart("files[]", source.name, source.asRequestBody(mime.toMediaTypeOrNull()))
            .build()
        val req = Request.Builder().url("https://pone.rs/upload").post(uploadBody)
            .header("Accept", "application/json").build()
        return client.newCall(req).await().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Upload foto gagal: HTTP ${response.code} ${body.take(240)}")
            extractUrl(body) ?: throw IOException("Upload selesai, tetapi URL foto tidak ditemukan: ${body.take(300)}")
        }
    }

    suspend fun enhance(context: Context, source: File, onStatus: (String) -> Unit): Triple<File, Uri?, String> =
        withContext(Dispatchers.IO) {
            val key = requireKey()
            val hostedUrl = uploadImage(source, onStatus)
            onStatus("Memproses foto dengan BeautyPlus AI…")
            val url = ENDPOINT.toHttpUrl().newBuilder()
                .addQueryParameter("apikey", key)
                .addQueryParameter("url", hostedUrl)
                .addQueryParameter("scene", "ai_hd")
                .build()
            val output = requestImage(url.toString(), context, "beautyplus")
            onStatus("Menyimpan hasil ke galeri…")
            val (uri, location) = HdFiles.saveToGallery(context, output, "image/jpeg", HdKind.PHOTO)
            Triple(output, uri, location)
        }

    internal suspend fun requestImage(url: String, context: Context, prefix: String): File = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().header("Accept", "image/*").build()
        val bytes = client.newCall(req).await().use { response ->
            val body = response.body ?: throw IOException("Server mengirim respons kosong.")
            val contentType = response.header("Content-Type").orEmpty()
            if (!response.isSuccessful) throw IOException("Pemrosesan gagal: HTTP ${response.code} ${body.string().take(400)}")
            if (!contentType.lowercase().startsWith("image/")) throw IOException("Respons bukan gambar ($contentType): ${body.string().take(300)}")
            if (body.contentLength() > 30L * 1024 * 1024) throw IOException("Hasil gambar terlalu besar (maksimal 30 MB).")
            body.bytes().also {
                if (it.size < 4 || it[0] != 0xFF.toByte() || it[1] != 0xD8.toByte()) throw IOException("Hasil server bukan JPEG yang valid.")
                if (it.size > 30 * 1024 * 1024) throw IOException("Hasil gambar terlalu besar (maksimal 30 MB).")
            }
        }
        val dir = File(context.cacheDir, "hd-image").also { it.mkdirs() }
        File(dir, "${prefix}_${System.currentTimeMillis()}.jpg").also { it.writeBytes(bytes) }
    }

    private fun extractUrl(raw: String): String? {
        fun fromJson(value: Any?, depth: Int = 0): String? {
            if (depth > 8 || value == null) return null
            when (value) {
                is JSONObject -> {
                    for (key in listOf("url", "download_url", "direct_url", "link", "src")) {
                        val s = value.optString(key)
                        if (s.startsWith("https://") || s.startsWith("http://")) return s
                    }
                    val keys = value.keys()
                    while (keys.hasNext()) fromJson(value.opt(keys.next()), depth + 1)?.let { return it }
                }
                is JSONArray -> for (i in 0 until value.length()) fromJson(value.opt(i), depth + 1)?.let { return it }
                is String -> if (value.startsWith("https://") || value.startsWith("http://")) return value
            }
            return null
        }
        return runCatching { fromJson(JSONObject(raw)) }.getOrNull()
            ?: runCatching { fromJson(JSONArray(raw)) }.getOrNull()
            ?: Regex("""https?://[^\s"'<>]+""").find(raw)?.value?.trimEnd(',', ')', ']')
    }
}

/** Dinonic Remini: GET /ai/remini?apikey=...&url=...; hasil berupa JPEG binary, bukan JSON. */
object ReminiApi {
    private const val ENDPOINT = "https://api.dinonic.web.id/ai/remini"

    suspend fun enhance(context: Context, source: File, onStatus: (String) -> Unit): Triple<File, Uri?, String> =
        withContext(Dispatchers.IO) {
            val key = BeautyPlusApi.requireKey()
            val hostedUrl = BeautyPlusApi.uploadImage(source, onStatus)
            onStatus("Memproses foto dengan Remini AI…")
            val url = ENDPOINT.toHttpUrl().newBuilder()
                .addQueryParameter("apikey", key)
                .addQueryParameter("url", hostedUrl)
                .build()
            val output = BeautyPlusApi.requestImage(url.toString(), context, "remini")
            onStatus("Menyimpan hasil ke galeri…")
            val (uri, location) = HdFiles.saveToGallery(context, output, "image/jpeg", HdKind.PHOTO)
            Triple(output, uri, location)
        }
}
