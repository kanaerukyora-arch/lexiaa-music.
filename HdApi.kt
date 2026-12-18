package com.lexiaa.music

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// =====================================================================================
//  HD-IN FOTO & VIDEO
//  Port dari dua script Node.js (khafaxyz):
//    - PixelCutUpscaler   (https://www.pixelcut.ai)  -> foto, 2x/4x/8x
//    - PhotoCatVideoEnhancer (https://photocat.com)  -> video, 2x/4x
//  Alur kedua script sama: init sesi (ambil token/cookie) -> upload -> mulai proses -> polling status -> unduh hasil.
//
//  CATATAN PENTING
//  - Ini BUKAN API resmi. Nama endpoint & field JSON-nya mengikuti script aslinya dan BELUM terbukti cocok dengan
//    server aslinya. Dokumentasi resmi PixelCut malah beda (api.developer.pixelcut.ai, wajib API key berbayar).
//    Kalau gagal, pesan error di layar memuat kode HTTP + cuplikan balasan server, dan tombol "Salin log" menyalin
//    catatan request terakhir. Dari situ endpoint-nya tinggal dibenerin di dua objek bawah (Pixelcut / Photocat).
//  - Script aslinya nggak mengisi baseURL axios (jadi request relatifnya nggak akan jalan di Node); di sini
//    baseURL diisi sesuai maksud script: www.pixelcut.ai dan photocat.com.
// =====================================================================================

class HdException(msg: String) : IOException(msg)

enum class HdKind { PHOTO, VIDEO }

/** Satu file hasil pilihan user, sudah disalin ke cache aplikasi. */
class HdInput(val file: File, val name: String, val ext: String, val mime: String, val kind: HdKind) {
    val sizeBytes: Long get() = file.length()
}

object HdLog {
    private val logs = java.util.ArrayDeque<String>()
    @Synchronized fun note(s: String) { logs.addLast(s.take(500)); while (logs.size > 40) logs.removeFirst() }
    @Synchronized fun dump(): String = logs.joinToString("\n")
}

private class MemJar : CookieJar {
    private val store = ConcurrentHashMap<String, CopyOnWriteArrayList<Cookie>>()
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val l = store.getOrPut(url.host) { CopyOnWriteArrayList() }
        l.removeAll { old -> cookies.any { it.name == old.name } }
        l.addAll(cookies)
    }
    override fun loadForRequest(url: HttpUrl): List<Cookie> = store[url.host].orEmpty().filter { it.matches(url) }
}

/** RequestBody dari file, melapor progres upload 0..1 */
internal class ProgressBody(val file: File, val type: okhttp3.MediaType?, val onProgress: (Float) -> Unit) : RequestBody() {
    override fun contentType() = type
    override fun contentLength() = file.length()
    override fun writeTo(sink: BufferedSink) {
        val total = file.length().coerceAtLeast(1)
        var sent = 0L
        file.inputStream().use { ins ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                sink.write(buf, 0, n)
                sent += n
                onProgress((sent.toDouble() / total).toFloat())
            }
        }
    }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { c ->
    c.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (!c.isCancelled) c.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { c.resume(response) }
    })
}

/** Satu sesi ke satu situs: cookie disimpan, token CSRF/Bearer ditempel ke tiap request (seperti axios.create di script). */
private class HdSession(val base: String, val referer: String, lang: String) {
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private val acceptLang = lang
    var csrf: String? = null
    var auth: String? = null

    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(MemJar())
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun req(url: String, ajax: Boolean = false): Request.Builder {
        val b = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", acceptLang)
            .header("Origin", base)
            .header("Referer", referer)
        csrf?.let { b.header("X-CSRF-Token", it) }
        auth?.let { b.header("Authorization", "Bearer $it") }
        if (ajax) b.header("X-Requested-With", "XMLHttpRequest")
        return b
    }

    /** Jalankan request, kembalikan (kode, isi teks). Tidak melempar kalau kode bukan 2xx; pemanggil yang memutuskan. */
    suspend fun text(r: Request): Pair<Int, String> {
        val resp = client.newCall(r).await()
        return withContext(Dispatchers.IO) {
            resp.use {
                val body = it.body?.string().orEmpty()
                HdLog.note("${r.method} ${r.url} -> ${it.code}, ${body.length} B: ${body.replace(Regex("\\s+"), " ").take(160)}")
                it.code to body
            }
        }
    }

    /** Seperti text() tapi wajib 2xx dan wajib JSON object */
    suspend fun json(r: Request, what: String): JSONObject {
        val (code, body) = text(r)
        if (code !in 200..299) throw HdException("$what gagal: HTTP $code — ${body.replace(Regex("\\s+"), " ").take(220)}")
        val t = body.trim()
        return try { JSONObject(t) }
        catch (e: Exception) {
            // kadang balasan berupa array atau teks
            runCatching { JSONArray(t).optJSONObject(0) }.getOrNull()
                ?: throw HdException("$what: balasan server bukan JSON — ${t.replace(Regex("\\s+"), " ").take(220)}")
        }
    }

    /** GET halaman awal buat ambil token (init() di script). Gagal init bukan akhir dunia: lanjut tanpa token. */
    suspend fun init(path: String, csrfPatterns: List<Regex>, authPatterns: List<Regex>) {
        try {
            val (code, html) = text(req(base + path).header("Accept", "text/html,application/xhtml+xml,*/*").build())
            if (code !in 200..299) { HdLog.note("init: HTTP $code (lanjut tanpa token)"); return }
            for (p in csrfPatterns) { val m = p.find(html); if (m != null) { csrf = m.groupValues[1]; break } }
            for (p in authPatterns) { val m = p.find(html); if (m != null) { auth = m.groupValues[1]; break } }
            HdLog.note("init: csrf=${if (csrf != null) "ada" else "tidak ada"} auth=${if (auth != null) "ada" else "tidak ada"}")
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { HdLog.note("init gagal: ${e.message} (lanjut tanpa token)") }
    }
}

// ------------------------------------------------------------------ pembaca JSON longgar (nama field di script serba "atau")

private fun findStr(o: JSONObject?, keys: List<String>, depth: Int = 0, onlyStr: Boolean = false): String? {
    if (o == null || depth > 4) return null
    for (k in keys) {
        if (o.has(k) && !o.isNull(k)) {
            val v = o.opt(k)
            if (v is String && v.isNotBlank()) return v
            if (!onlyStr && v is Number) return v.toString()
        }
    }
    for (k in listOf("data", "result", "task", "output", "payload")) findStr(o.optJSONObject(k), keys, depth + 1, onlyStr)?.let { return it }
    return null
}

private fun findNum(o: JSONObject?, keys: List<String>): Double {
    val s = findStr(o, keys) ?: return 0.0
    return s.toDoubleOrNull() ?: 0.0
}

/** Hasil satu putaran polling */
private class Poll(val state: String, val progress: Int, val url: String?, val error: String?)

private fun parsePoll(o: JSONObject): Poll {
    val state = (findStr(o, listOf("status", "state"), onlyStr = true) ?: "processing").lowercase()
    val prog = findNum(o, listOf("progress", "percentage", "percent")).toInt().coerceIn(0, 100)
    val url = findStr(o, listOf("download_url", "output_url", "result_url", "url"))
    val err = findStr(o, listOf("error", "message"))
    return Poll(state, prog, url, err)
}

private val doneStates = setOf("completed", "complete", "done", "success", "succeeded", "finished")
private val failStates = setOf("failed", "failure", "error", "cancelled", "canceled")

private suspend fun HdSession.waitFor(
    statusUrl: String, maxWaitSec: Int, pollMs: Long, onState: (Int, String) -> Unit
): String {
    val t0 = System.currentTimeMillis()
    var errCount = 0
    while (true) {
        val (code, body) = try { text(req(statusUrl, ajax = true).build()) } catch (e: CancellationException) { throw e } catch (e: Exception) { -1 to "" }
        val o = runCatching { JSONObject(body.trim()) }.getOrNull()
        if (code !in 200..299 || o == null) {
            // script aslinya: status null -> tidur lalu ulang. Tapi jangan muter selamanya kalau endpoint-nya memang salah.
            errCount++
            if (errCount >= 6) throw HdException("Cek status gagal terus (HTTP $code) — ${body.replace(Regex("\\s+"), " ").take(200)}")
        } else {
            errCount = 0
            val p = parsePoll(o)
            onState(p.progress, p.state)
            if (p.state in doneStates || (p.url != null && p.progress >= 100 && p.state !in failStates)) {
                return p.url ?: throw HdException("Proses selesai tapi server nggak ngasih link hasil")
            }
            if (p.state in failStates) throw HdException("Server gagal memproses: ${p.error ?: p.state}")
        }
        if ((System.currentTimeMillis() - t0) / 1000 > maxWaitSec) throw HdException("Kelamaan nunggu hasil (lebih dari ${maxWaitSec / 60} menit)")
        delay(pollMs)
    }
}

/** Unduh hasil ke file cache. Kalau link relatif, ditempel ke base. */
private suspend fun HdSession.download(url: String, dest: File, onProgress: (Float) -> Unit): String {
    val abs = if (url.startsWith("http")) url else base.trimEnd('/') + "/" + url.trimStart('/')
    val resp = client.newCall(req(abs).header("Accept", "*/*").build()).await()
    return withContext(Dispatchers.IO) {
        resp.use { r ->
            HdLog.note("GET $abs -> ${r.code} ${r.header("Content-Type")}")
            if (!r.isSuccessful) throw HdException("Unduh hasil gagal: HTTP ${r.code}")
            val ct = r.header("Content-Type").orEmpty().lowercase()
            if (ct.contains("json") || ct.contains("html")) throw HdException("Link hasil ternyata bukan file (${ct.take(40)})")
            val body = r.body ?: throw HdException("Unduh hasil: isi kosong")
            val total = body.contentLength()
            var got = 0L
            body.byteStream().use { ins ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        if (total > 0) onProgress((got.toDouble() / total).toFloat())
                    }
                }
            }
            if (got < 1024) throw HdException("File hasil terlalu kecil ($got B), kemungkinan bukan hasil yang benar")
            ct
        }
    }
}

// =====================================================================================
//  FOTO: PixelCut  (port PixelCutUpscaler)
// =====================================================================================

object Pixelcut {
    private const val BASE = "https://www.pixelcut.ai"
    private val csrfRe = listOf(
        Regex("""csrfToken["'\s]*[:=]\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""csrf[_-]token["'\s]*[:=]\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""<meta[^>]*csrf[^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex(""""csrfToken":"([^"]+)"""", RegexOption.IGNORE_CASE)
    )
    private val authRe = listOf(
        Regex("""auth[_-]token["'\s]*[:=]\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex(""""token":"([^"]+)"""", RegexOption.IGNORE_CASE),
        Regex(""""accessToken":"([^"]+)"""", RegexOption.IGNORE_CASE)
    )

    val scales = listOf(2, 4, 8)

    /** Mengembalikan (file hasil, mime). onStep(teks, 0..1 atau -1 kalau nggak tentu) */
    suspend fun run(input: HdInput, scale: Int, outDir: File, onStep: (String, Float) -> Unit): Pair<File, String> {
        val s = HdSession(BASE, "$BASE/id/peningkat-kualitas-gambar", "id-ID,id;q=0.9,en;q=0.8")
        onStep("Menyiapkan sesi…", -1f)
        s.init("/id/peningkat-kualitas-gambar", csrfRe, authRe)

        // upload
        onStep("Mengunggah foto…", 0f)
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", input.name, ProgressBody(input.file, input.mime.toMediaTypeOrNull()) { onStep("Mengunggah foto…", it) })
            .addFormDataPart("type", "upscale")
            .build()
        val up = s.json(s.req("$BASE/api/v1/upload", ajax = true).post(form).build(), "Upload")
        val taskId = findStr(up, listOf("task_id", "id", "taskId")) ?: throw HdException("Upload berhasil tapi server nggak ngasih task id — ${up.toString().take(200)}")
        HdLog.note("pixelcut task=$taskId")

        // mulai upscale (payload persis seperti script)
        onStep("Memulai proses ${scale}x…", -1f)
        val payload = JSONObject()
            .put("task_id", taskId).put("scale", scale)
            .put("enhance_quality", true).put("preserve_color", true).put("remove_noise", true).put("sharpen", true)
            .put("face_enhance", false).put("creative", false).put("creativity", 0.5).put("resemblance", 0.8)
        s.json(
            s.req("$BASE/api/v1/upscale", ajax = true).post(payload.toString().toRequestBody("application/json".toMediaTypeOrNull())).build(),
            "Mulai upscale"
        )

        // polling status (1,5 dtk, maks 300 dtk seperti script)
        val url = s.waitFor("$BASE/api/v1/status/$taskId", 300, 1500) { p, st -> onStep("Memproses… $p% · $st", if (p > 0) p / 100f else -1f) }

        // unduh
        onStep("Mengunduh hasil…", 0f)
        val dest = File(outDir, "hd_${System.currentTimeMillis()}.${input.ext}")
        val ct = s.download(url, dest) { onStep("Mengunduh hasil…", it) }
        return dest to (ct.substringBefore(';').takeIf { it.startsWith("image/") } ?: input.mime)
    }
}

// =====================================================================================
//  VIDEO: PhotoCat  (port PhotoCatVideoEnhancer)
// =====================================================================================

object Photocat {
    private const val BASE = "https://photocat.com"
    private val csrfRe = listOf(
        Regex("""csrf[_-]token["'\s]*[:=]\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""<meta[^>]*csrf[^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    )

    val scales = listOf(2, 4)

    suspend fun run(input: HdInput, scale: Int, outDir: File, onStep: (String, Float) -> Unit): Pair<File, String> {
        val s = HdSession(BASE, "$BASE/ai-video-enhancer/", "en-US,en;q=0.9")
        onStep("Menyiapkan sesi…", -1f)
        s.init("/ai-video-enhancer/", csrfRe, emptyList())

        onStep("Mengunggah video…", 0f)
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", input.name, ProgressBody(input.file, input.mime.toMediaTypeOrNull()) { onStep("Mengunggah video…", it) })
            .addFormDataPart("type", "video_enhance")
            .build()
        val up = s.json(s.req("$BASE/api/upload", ajax = true).post(form).build(), "Upload")
        val taskId = findStr(up, listOf("task_id", "id")) ?: throw HdException("Upload berhasil tapi server nggak ngasih task id — ${up.toString().take(200)}")
        HdLog.note("photocat task=$taskId")

        onStep("Memulai proses ${scale}x…", -1f)
        val payload = JSONObject().put("task_id", taskId).put("scale", scale).put("denoise", true).put("sharpen", true).put("stabilize", false).put("fps", "auto")
        s.json(
            s.req("$BASE/api/enhance", ajax = true).post(payload.toString().toRequestBody("application/json".toMediaTypeOrNull())).build(),
            "Mulai enhance"
        )

        // video lebih lama: polling 3 dtk, maks 600 dtk seperti script
        val url = s.waitFor("$BASE/api/status/$taskId", 600, 3000) { p, st -> onStep("Memproses… $p% · $st", if (p > 0) p / 100f else -1f) }

        onStep("Mengunduh hasil…", 0f)
        val dest = File(outDir, "hd_${System.currentTimeMillis()}.mp4")
        val ct = s.download(url, dest) { onStep("Mengunduh hasil…", it) }
        return dest to (ct.substringBefore(';').takeIf { it.startsWith("video/") } ?: "video/mp4")
    }
}

// =====================================================================================
//  FILE: salin pilihan user ke cache, simpan hasil ke galeri
// =====================================================================================

object HdFiles {
    private val photoExt = setOf("jpg", "jpeg", "png", "heic", "webp")
    private val videoExt = setOf("mp4", "mov", "avi", "mkv", "webm")
    const val MAX_PHOTO = 50L * 1024 * 1024
    const val MAX_VIDEO = 500L * 1024 * 1024

    fun cacheDir(ctx: Context): File = File(ctx.cacheDir, "hd").also { it.mkdirs() }

    fun cleanup(ctx: Context) { runCatching { cacheDir(ctx).listFiles()?.forEach { it.delete() } } }

    /** Salin Uri pilihan ke cache; cek format & ukuran seperti script (jpg/jpeg/png/heic/webp ≤50MB; mp4/mov/avi/mkv/webm). */
    suspend fun import(ctx: Context, uri: Uri, kind: HdKind): HdInput = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        var name = "file"
        var size = -1L
        cr.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
            }
        }
        val mimeIn = cr.getType(uri).orEmpty()
        var ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeIn).orEmpty().lowercase()
        val allowed = if (kind == HdKind.PHOTO) photoExt else videoExt
        if (ext !in allowed) throw HdException("Format .$ext nggak didukung. Pakai: ${allowed.joinToString(", ")}")
        val max = if (kind == HdKind.PHOTO) MAX_PHOTO else MAX_VIDEO
        if (size > max) throw HdException("File kegedean (${size / 1024 / 1024} MB, maks ${max / 1024 / 1024} MB)")

        val dest = File(cacheDir(ctx), "in_${System.currentTimeMillis()}.$ext")
        cr.openInputStream(uri)?.use { ins -> dest.outputStream().use { ins.copyTo(it) } } ?: throw HdException("Nggak bisa membuka file")
        if (dest.length() > max) { dest.delete(); throw HdException("File kegedean (maks ${max / 1024 / 1024} MB)") }
        val mime = when {
            kind == HdKind.PHOTO && ext in setOf("jpg", "jpeg") -> "image/jpeg"
            kind == HdKind.PHOTO -> "image/$ext"
            ext == "mov" -> "video/quicktime"
            ext == "mkv" -> "video/x-matroska"
            ext == "avi" -> "video/x-msvideo"
            else -> "video/$ext"
        }
        HdInput(dest, name, ext, mime, kind)
    }

    /** Simpan ke galeri (Android 10+: Pictures/Lexiaa HD atau Movies/Lexiaa HD). Android lama: folder file aplikasi. Mengembalikan Uri untuk dibuka (atau null) + teks lokasi. */
    suspend fun saveToGallery(ctx: Context, src: File, mime: String, kind: HdKind): Pair<Uri?, String> = withContext(Dispatchers.IO) {
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: src.extension
        val fname = "Lexiaa_HD_${System.currentTimeMillis()}.$ext"
        if (Build.VERSION.SDK_INT >= 29) {
            val coll = if (kind == HdKind.PHOTO) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val dir = (if (kind == HdKind.PHOTO) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES) + "/Lexiaa HD"
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fname)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(coll, cv) ?: throw HdException("Gagal menyimpan ke galeri")
            ctx.contentResolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
            cv.clear(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
            ctx.contentResolver.update(uri, cv, null, null)
            uri to dir
        } else {
            val d = ctx.getExternalFilesDir(if (kind == HdKind.PHOTO) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES) ?: ctx.filesDir
            val f = File(d, fname)
            src.copyTo(f, overwrite = true)
            null to f.absolutePath
        }
    }
}
