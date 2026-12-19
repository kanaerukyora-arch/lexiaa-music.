package com.lexiaa.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// =====================================================================================
//  UNDUH MEDIA - lapisan data
//  Port dari script Node.js "All-in-One Media Downloader" (Khafa). Layanan pihak ketiga download.nezumi.eu.cc.
//  TikTok: bentuk JSON sudah diketahui (data.video / videoWM / audio). Platform lain (IG, YT, FB, Pinterest, Spotify)
//  dibaca dengan pemindai umum yang mencari semua link http di dalam data lalu menebak jenisnya dari ekstensi / nama key.
//  Kalau ada platform yang hasilnya salah, tekan "Salin log" lalu kirim isinya supaya parser-nya dipertajam.
//  Nggak ada data cadangan palsu: error ditampilkan apa adanya.
// =====================================================================================

class MediaDlException(msg: String) : IOException(msg)

enum class DlKind { VIDEO, AUDIO, IMAGE }

data class DlOption(val label: String, val url: String, val kind: DlKind, val ext: String)

data class DlResult(
    val platform: String,
    val title: String,
    val author: String,
    val thumbnail: String?,
    val options: List<DlOption>
)

object MediaDl {
    const val BASE = "https://download.nezumi.eu.cc"
    const val UA = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36"

    val platformNames = mapOf(
        "tiktok" to "TikTok", "instagram" to "Instagram", "youtube" to "YouTube",
        "facebook" to "Facebook", "pinterest" to "Pinterest", "spotify" to "Spotify"
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).followRedirects(true).build()

    private val logs = java.util.ArrayDeque<String>()
    @Synchronized fun note(s: String) { logs.addLast(s.take(3000)); while (logs.size > 40) logs.removeFirst() }
    @Synchronized fun dump(): String = logs.joinToString("\n")

    private val patterns = listOf(
        Regex("tiktok\\.com", RegexOption.IGNORE_CASE) to "tiktok",
        Regex("instagram\\.com", RegexOption.IGNORE_CASE) to "instagram",
        Regex("(youtube\\.com|youtu\\.be)", RegexOption.IGNORE_CASE) to "youtube",
        Regex("(facebook\\.com|fb\\.watch)", RegexOption.IGNORE_CASE) to "facebook",
        Regex("(pinterest\\.com|pin\\.it)", RegexOption.IGNORE_CASE) to "pinterest",
        Regex("spotify\\.com", RegexOption.IGNORE_CASE) to "spotify"
    )

    fun detectPlatform(url: String): String? = patterns.firstOrNull { it.first.containsMatchIn(url) }?.second

    suspend fun fetch(link: String): DlResult = withContext(Dispatchers.IO) {
        val url = link.trim()
        if (url.isEmpty()) throw MediaDlException("Link tidak boleh kosong")
        if (!url.startsWith("http://") && !url.startsWith("https://")) throw MediaDlException("Link harus diawali http:// atau https://")
        val platform = detectPlatform(url) ?: throw MediaDlException("Platform belum didukung. Yang bisa: TikTok, Instagram, YouTube, Facebook, Pinterest, Spotify")

        val endpoint = "$BASE/api/$platform?url=${URLEncoder.encode(url, "UTF-8")}"
        val req = Request.Builder().url(endpoint)
            .header("Accept", "application/json")
            .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Referer", "$BASE/")
            .header("User-Agent", UA).build()

        val text = try {
            client.newCall(req).execute().use { r ->
                val t = r.body?.string().orEmpty()
                note("GET /api/$platform url=$url -> ${r.code}, ${t.length} B:\n${t.take(2500)}")
                if (!r.isSuccessful) {
                    val why = runCatching { JSONObject(t).let { it.optString("error").ifBlank { it.optString("message") } } }.getOrNull().orEmpty()
                    throw MediaDlException("Server membalas HTTP ${r.code}" + if (why.isNotBlank()) ": $why" else "")
                }
                t
            }
        } catch (e: MediaDlException) { throw e
        } catch (e: java.net.SocketTimeoutException) { throw MediaDlException("Request timeout, coba lagi")
        } catch (e: IOException) { note("jaringan gagal: ${e.message}"); throw MediaDlException("Gagal terhubung: ${e.message ?: "cek koneksi internet"}") }

        val root = runCatching { JSONObject(text) }.getOrNull() ?: throw MediaDlException("Respons bukan JSON. Tekan Salin log untuk melihat isinya")
        if (root.has("status") && root.optBoolean("status", true).not()) {
            val why = root.optString("message").ifBlank { root.optString("error") }
            throw MediaDlException(why.ifBlank { "Server menolak link ini" })
        }
        val data = root.optJSONObject("data") ?: root.optJSONObject("result") ?: root
        val result = parse(platform, data)
        if (result.options.isEmpty()) throw MediaDlException("Link unduhan nggak ditemukan di respons. Tekan Salin log lalu kirim isinya supaya parser-nya diperbaiki")
        result
    }

    // ------------------------------------------------------------------------- parsing

    private fun parse(platform: String, data: JSONObject): DlResult {
        val title = firstString(data, "caption", "title", "desc", "description", "name")
            .replace(Regex("\\s+"), " ").trim().ifBlank { platformNames[platform] ?: platform }
        val author = when (val a = data.opt("author")) {
            is JSONObject -> a.optString("nickname").ifBlank { a.optString("uniqueId") }.ifBlank { a.optString("name") }
            is String -> a
            else -> firstString(data, "uploader", "channel", "username")
        }
        var thumb: String? = null
        for (k in listOf("thumbnail", "thumb", "cover", "poster", "image", "preview")) {
            val v = data.opt(k)
            if (v is String && v.startsWith("http")) { thumb = v; break }
        }
        if (thumb == null) (data.opt("author") as? JSONObject)?.let { a ->
            thumb = listOf("avatarMedium", "avatarThumb", "avatarLarger").map { a.optString(it) }.firstOrNull { it.startsWith("http") }
        }

        val opts = ArrayList<DlOption>()
        if (platform == "tiktok" && data.optString("video").startsWith("http")) {
            data.optString("video").takeIf { it.startsWith("http") }?.let { opts += DlOption("Video tanpa watermark", it, DlKind.VIDEO, "mp4") }
            data.optString("videoWM").takeIf { it.startsWith("http") }?.let { opts += DlOption("Video dengan watermark", it, DlKind.VIDEO, "mp4") }
            data.optString("audio").takeIf { it.startsWith("http") }?.let { opts += DlOption("Audio (MP3)", it, DlKind.AUDIO, "mp3") }
            // slideshow foto (kalau ada)
            (data.opt("images") as? JSONArray)?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.startsWith("http") }?.let { opts += DlOption("Foto ${i + 1}", it, DlKind.IMAGE, "jpg") }
            }
        } else {
            val seen = HashSet<String>()
            scan(data, "", opts, seen)
        }
        return DlResult(platform, title, author, thumb, opts.take(14))
    }

    private val skipKeys = setOf("author", "user", "owner", "statistic", "stats", "music", "thumbnail", "thumb", "cover", "poster", "avatar", "avatarlarger", "avatarmedium", "avatarthumb", "icon", "profile")
    private val videoExt = setOf("mp4", "webm", "mkv", "mov", "m4v", "3gp")
    private val audioExt = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif")

    private fun scan(v: Any?, key: String, out: MutableList<DlOption>, seen: MutableSet<String>, parent: JSONObject? = null) {
        when (v) {
            is JSONObject -> {
                val it = v.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    if (k.lowercase() in skipKeys) continue
                    scan(v.opt(k), k, out, seen, v)
                }
            }
            is JSONArray -> for (i in 0 until v.length()) scan(v.opt(i), key, out, seen, parent)
            is String -> {
                if (!v.startsWith("http") || !seen.add(v)) return
                val ext = v.substringBefore('?').substringAfterLast('.', "").lowercase().takeIf { it.length in 2..5 }.orEmpty()
                val k = key.lowercase()
                val kind = when {
                    ext in videoExt -> DlKind.VIDEO
                    ext in audioExt -> DlKind.AUDIO
                    ext in imageExt -> DlKind.IMAGE
                    "video" in k || "mp4" in k || k == "hd" || k == "sd" -> DlKind.VIDEO
                    "audio" in k || "mp3" in k || "music" in k -> DlKind.AUDIO
                    "image" in k || "photo" in k || "pic" in k -> DlKind.IMAGE
                    k == "url" || k == "download" || k == "link" || "download" in k -> DlKind.VIDEO
                    else -> return
                }
                val extFinal = if (ext.isNotEmpty() && (ext in videoExt || ext in audioExt || ext in imageExt)) ext
                else when (kind) { DlKind.VIDEO -> "mp4"; DlKind.AUDIO -> "mp3"; DlKind.IMAGE -> "jpg" }
                val quality = parent?.let { p -> listOf("quality", "resolution", "label", "format", "size").map { p.optString(it) }.firstOrNull { it.isNotBlank() } }.orEmpty()
                val base = when (kind) { DlKind.VIDEO -> "Video"; DlKind.AUDIO -> "Audio"; DlKind.IMAGE -> "Foto" }
                val nth = out.count { it.kind == kind } + 1
                val label = buildString {
                    append(base)
                    if (quality.isNotBlank()) append(" · ").append(quality) else if (kind != DlKind.VIDEO || nth > 1) append(" $nth")
                    append(" (").append(extFinal.uppercase()).append(")")
                }
                out += DlOption(label, v, kind, extFinal)
            }
        }
    }

    private fun firstString(o: JSONObject, vararg keys: String): String {
        for (k in keys) { val s = o.optString(k); if (s.isNotBlank() && s != "null") return s }
        return ""
    }
}
