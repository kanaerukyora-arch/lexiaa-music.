package com.lexiaa.music

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * BeautyPlus enhancer (foto + video), lewat endpoint Dinonic yang sama: scene=ai_hd.
 * Sumber diunggah ke pone.rs karena endpoint Dinonic menerima URL publik.
 * Foto: balasan JPEG langsung. Video: balasan yang dikenali = file video langsung, atau JSON berisi tautan hasil.
 * Format selain itu TIDAK ditebak: isi balasan ditampilkan di pesan error supaya bisa dibenerin.
 */
object BeautyPlusApi {
    const val MAX_VIDEO_BYTES = 100L * 1024 * 1024
    private const val MAX_RESULT_BYTES = 500L * 1024 * 1024
    private const val ENDPOINT = "https://api.dinonic.web.id/tools/beautyplus-hd"
    private const val MAX_ATTEMPTS = 6
    // 502/504 = gateway, 522/523/524 = Cloudflare timeout ke origin
    private val RETRY_CODES = setOf(502, 504, 522, 523, 524)

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .callTimeout(240, TimeUnit.SECONDS)
        .build()

    // Video bisa diproses beberapa menit: timeout jauh lebih panjang.
    private val videoClient = client.newBuilder()
        .readTimeout(12, TimeUnit.MINUTES)
        .writeTimeout(5, TimeUnit.MINUTES)
        .callTimeout(25, TimeUnit.MINUTES)
        .build()

    private fun requireKey(): String {
        val key = BuildConfig.DINONIC_API_KEY.trim()
        if (key.isBlank()) {
            throw IOException("API key Dinonic nggak ikut ke APK ini (build #${BuildConfig.VERSION_CODE}). Pastikan GitHub Secret DINONIC_API_KEY ada di Settings > Secrets and variables > Actions > Repository secrets, jalankan ulang workflow Build APK, lalu pasang APK dari run terbaru.")
        }
        return key
    }

    private suspend fun uploadToPone(
        http: OkHttpClient, source: File, mime: String, noun: String, onProgress: (Float) -> Unit
    ): String {
        val uploadBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("files[]", source.name, ProgressBody(source, mime.toMediaTypeOrNull(), onProgress))
            .build()
        val uploadReq = Request.Builder()
            .url("https://pone.rs/upload")
            .post(uploadBody)
            .header("Accept", "application/json")
            .build()
        return http.newCall(uploadReq).await().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Upload $noun gagal: HTTP ${response.code} ${body.take(240)}")
            extractUrl(body) ?: throw IOException("Upload selesai, tetapi URL $noun tidak ditemukan pada respons server: ${body.take(300)}")
        }
    }

    private fun apiUrl(key: String, hostedUrl: String) = ENDPOINT.toHttpUrl().newBuilder()
        .addQueryParameter("apikey", key)
        .addQueryParameter("url", hostedUrl)
        .addQueryParameter("scene", "ai_hd")
        .build()

    // ------------------------------------------------------------------ FOTO

    suspend fun enhance(
        context: Context,
        source: File,
        onStatus: (String) -> Unit
    ): Triple<File, Uri?, String> = withContext(Dispatchers.IO) {
        val key = requireKey()
        if (!source.isFile || source.length() <= 0L) throw IOException("File foto tidak ditemukan atau kosong.")
        if (source.length() > 20L * 1024 * 1024) throw IOException("Ukuran foto maksimal 20 MB.")

        onStatus("Mengunggah foto sementara…")
        val mime = when (source.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
        val hostedUrl = uploadToPone(client, source, mime, "foto") { }

        onStatus("Memproses foto dengan BeautyPlus AI…")
        val apiReq = Request.Builder()
            .url(apiUrl(key, hostedUrl))
            .get()
            .header("Accept", "image/*")
            .build()

        val resultBytes = client.newCall(apiReq).await().use { response ->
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

    // ----------------------------------------------------------------- VIDEO

    /**
     * @param onStatus teks tahap (diawali "Mengunggah" / "Memproses" / "Menyimpan" supaya UI tahu tahap ke berapa)
     * @param onProgress 0..1 untuk unggah & simpan, -1 = tidak tentu (sedang diproses server)
     */
    suspend fun enhanceVideo(
        context: Context,
        source: File,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit
    ): Triple<File, Uri?, String> = withContext(Dispatchers.IO) {
        val key = requireKey()
        if (!source.isFile || source.length() <= 0L) throw IOException("File video tidak ditemukan atau kosong.")
        if (source.length() > MAX_VIDEO_BYTES) throw IOException("Ukuran video maksimal ${MAX_VIDEO_BYTES / 1024 / 1024} MB.")

        onStatus("Mengunggah video sementara…")
        onProgress(0f)
        var lastPct = -1
        val hostedUrl = uploadToPone(videoClient, source, videoMime(source.extension), "video") { p ->
            val pct = (p * 100).toInt()
            if (pct != lastPct) { lastPct = pct; onProgress(p) }
        }
        HdLog.note("BeautyPlus video: terunggah -> $hostedUrl (${source.length() / 1024} KB)")

        onProgress(-1f)
        onStatus("Memproses video dengan BeautyPlus AI…")
        val startedAt = System.currentTimeMillis()
        val ticker: Job = launch {
            while (true) {
                delay(1000)
                val s = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
                onStatus("Memproses video dengan BeautyPlus AI… %d:%02d".format(s / 60, s % 60))
            }
        }
        val outDir = File(context.cacheDir, "beautyplus").also { it.mkdirs() }
        val (output, mime) = try {
            fetchVideoResult(apiUrl(key, hostedUrl).toString(), hostedUrl, outDir, ticker, onStatus, onProgress)
        } finally {
            ticker.cancel()
        }

        onProgress(-1f)
        onStatus("Menyimpan hasil ke galeri…")
        val (uri, location) = HdFiles.saveToGallery(context, output, mime, HdKind.VIDEO)
        Triple(output, uri, location)
    }

    private suspend fun fetchVideoResult(
        url: String, hostedUrl: String, outDir: File, ticker: Job,
        onStatus: (String) -> Unit, onProgress: (Float) -> Unit
    ): Pair<File, String> {
        val req = Request.Builder().url(url).get().header("Accept", "video/*,application/json,*/*").build()
        // Cloudflare di depan API memutus koneksi setelah ~120 dtk (524) walau server masih memproses.
        // Ulangi permintaan yang sama (URL sumber sama) beberapa kali; kalau server menyimpan hasil, percobaan berikutnya langsung berhasil.
        var attempt = 1
        while (true) {
            val result = fetchVideoOnce(req, hostedUrl, outDir, ticker, onStatus, onProgress, attempt)
            if (result != null) return result
            attempt++
            onStatus("Server masih memproses video… percobaan $attempt/$MAX_ATTEMPTS")
            delay(5000)
        }
    }

    /** Satu percobaan. Mengembalikan null kalau gateway timeout (boleh diulang). */
    private suspend fun fetchVideoOnce(
        req: Request, hostedUrl: String, outDir: File, ticker: Job,
        onStatus: (String) -> Unit, onProgress: (Float) -> Unit, attempt: Int
    ): Pair<File, String>? {
        return videoClient.newCall(req).await().use { response ->
            if (response.code in RETRY_CODES) {
                HdLog.note("BeautyPlus video: HTTP ${response.code} (percobaan $attempt/$MAX_ATTEMPTS)")
                if (attempt >= MAX_ATTEMPTS) {
                    ticker.cancel()
                    throw IOException("BeautyPlus belum selesai setelah $MAX_ATTEMPTS percobaan (HTTP ${response.code}). Server memproses terlalu lama; coba video yang lebih pendek.")
                }
                return@use null
            }
            ticker.cancel()
            val body = response.body ?: throw IOException("Server BeautyPlus mengirim respons kosong.")
            val ct = response.header("Content-Type").orEmpty().lowercase().substringBefore(';').trim()
            HdLog.note("BeautyPlus video: HTTP ${response.code} $ct len=${body.contentLength()}")
            if (!response.isSuccessful) throw IOException("BeautyPlus gagal: HTTP ${response.code} ${body.string().take(400)}")

            if (ct.startsWith("video/") || ct == "application/octet-stream") {
                return@use saveVideoBody(body, ct, outDir, onStatus, onProgress)
            }

            // Bukan video langsung: hanya JSON berisi tautan hasil yang dikenali.
            if (body.contentLength() > 1024 * 1024) throw IOException("Respons BeautyPlus tidak dikenali ($ct, ${body.contentLength()} byte).")
            val text = body.string()
            HdLog.note("BeautyPlus video: respons teks -> ${text.take(400)}")
            val looksJson = ct.contains("json") || text.trimStart().let { it.startsWith("{") || it.startsWith("[") }
            val link = if (looksJson) extractUrl(text, skip = hostedUrl) else null
            if (link == null) {
                throw IOException("Respons BeautyPlus untuk video bukan file video dan tidak berisi tautan hasil ($ct): ${text.take(400)}")
            }
            onStatus("Menyimpan hasil video… 0%")
            val dl = Request.Builder().url(link).get().build()
            videoClient.newCall(dl).await().use { r2 ->
                val b2 = r2.body ?: throw IOException("Unduhan hasil video kosong.")
                if (!r2.isSuccessful) throw IOException("Unduh hasil video gagal: HTTP ${r2.code} ${b2.string().take(240)}")
                val ct2 = r2.header("Content-Type").orEmpty().lowercase().substringBefore(';').trim()
                saveVideoBody(b2, ct2, outDir, onStatus, onProgress)
            }
        }
    }

    private suspend fun saveVideoBody(
        body: ResponseBody, ct: String, outDir: File,
        onStatus: (String) -> Unit, onProgress: (Float) -> Unit
    ): Pair<File, String> {
        val mime = if (ct.startsWith("video/")) ct else "video/mp4"
        val ext = when (mime) {
            "video/quicktime" -> "mov"
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            else -> "mp4"
        }
        val dest = File(outDir, "beautyplus_${System.currentTimeMillis()}.$ext")
        val total = body.contentLength()
        var done = 0L
        var lastPct = -1
        onStatus("Menyimpan hasil video… 0%")
        onProgress(if (total > 0) 0f else -1f)
        try {
            body.byteStream().use { ins ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done > MAX_RESULT_BYTES) throw IOException("Hasil video terlalu besar (maksimal ${MAX_RESULT_BYTES / 1024 / 1024} MB).")
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(done.toFloat() / total)
                                onStatus("Menyimpan hasil video… $pct%")
                            }
                        }
                    }
                }
            }
            if (!looksLikeVideo(dest)) throw IOException("Hasil dari server bukan file video yang valid (${dest.length()} byte).")
        } catch (e: Throwable) {
            dest.delete()
            throw e
        }
        return dest to mime
    }

    /** MP4/MOV: kotak "ftyp" di byte 4..7. WebM/MKV: header EBML 1A 45 DF A3. */
    private fun looksLikeVideo(f: File): Boolean {
        if (f.length() < 1024) return false
        val head = ByteArray(12)
        val n = f.inputStream().use { it.read(head) }
        if (n < 12) return false
        val ftyp = head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() && head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
        val ebml = head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        return ftyp || ebml
    }

    private fun videoMime(ext: String) = when (ext.lowercase()) {
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        else -> "video/mp4"
    }

    private fun extractUrl(raw: String, skip: String? = null): String? {
        // pone.rs normally returns JSON. Search recursively first, then fall back to URL extraction.
        fun fromJson(value: Any?, depth: Int = 0): String? {
            if (depth > 8 || value == null) return null
            when (value) {
                is JSONObject -> {
                    val preferred = listOf("url", "download_url", "direct_url", "link", "src")
                    for (key in preferred) {
                        val s = value.optString(key).takeIf { (it.startsWith("https://") || it.startsWith("http://")) && it != skip }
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
                is String -> if ((value.startsWith("https://") || value.startsWith("http://")) && value != skip) return value
            }
            return null
        }
        val parsed = runCatching { fromJson(JSONObject(raw)) }.getOrNull()
            ?: runCatching { fromJson(JSONArray(raw)) }.getOrNull()
        if (parsed != null) return parsed
        return Regex("""https?://[^\s"'<>]+""").findAll(raw).map { it.value.trimEnd(',', ')', ']') }.firstOrNull { it != skip }
    }
}
