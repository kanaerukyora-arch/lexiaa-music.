package com.lexiaa.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

// =====================================================================================
//  TERABOX - lapisan data
//  Port dari script Node.js "playterabox" (Khafa). Pakai layanan pihak ketiga playterabox.com.
//  Token = md5(SALT + timestamp + "/api/stream.php"). SALT hasil bongkar JS situs: kalau suatu saat
//  semua link mendadak gagal (HTTP 401/403), kemungkinan besar salt-nya diganti situsnya.
//  Nggak ada data cadangan palsu: error ditampilkan apa adanya, "Salin log" menyalin catatan request terakhir.
// =====================================================================================

class TeraboxException(msg: String) : IOException(msg)

data class TbFile(
    val name: String,
    val size: String,
    val sizeBytes: Long,
    val duration: String,
    val quality: String,
    val thumbnail: String?,
    val downloadLink: String?,
    val normalDlink: String?,
    val fastStreamUrl: String?,
    val subtitleUrl: String?
) {
    /** link terbaik untuk diputar; null kalau situs nggak ngasih link stream */
    val playUrl: String? get() = fastStreamUrl?.takeIf { it.isNotBlank() }
    /** link terbaik untuk diunduh */
    val saveUrl: String? get() = downloadLink?.takeIf { it.isNotBlank() } ?: normalDlink?.takeIf { it.isNotBlank() }
}

data class TbResult(val files: List<TbFile>, val totalFiles: Int, val totalFolders: Int)

object Terabox {
    const val BASE = "https://playterabox.com"
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val SALT = "T9do@SM1?xGn5"
    private const val PATH = "/api/stream.php"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).followRedirects(true).build()

    private val logs = java.util.ArrayDeque<String>()
    @Synchronized fun note(s: String) { logs.addLast(s.take(1500)); while (logs.size > 60) logs.removeFirst() }
    @Synchronized fun dump(): String = logs.joinToString("\n")

    private fun token(ts: Long): String =
        MessageDigest.getInstance("MD5").digest((SALT + ts + PATH).toByteArray()).joinToString("") { "%02x".format(it) }

    /** Terima link share Terabox (terabox.com, 1024terabox.com, teraboxapp.com, dll). */
    fun looksLikeTerabox(u: String): Boolean {
        val s = u.trim().lowercase()
        return s.startsWith("http") && s.contains("tera") && (s.contains("/s/") || s.contains("surl="))
    }

    suspend fun fetch(link: String): TbResult = withContext(Dispatchers.IO) {
        val url = link.trim()
        if (!looksLikeTerabox(url)) throw TeraboxException("Itu bukan link share Terabox (bentuknya https://…terabox.com/s/…)")
        val ts = System.currentTimeMillis() / 1000
        val endpoint = "$BASE/api/fetch-video?token=${token(ts)}&t=$ts"
        val body = JSONObject().put("url", url).toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url(endpoint).post(body)
            .header("Accept", "*/*").header("Origin", BASE).header("Referer", "$BASE/").header("User-Agent", UA).build()
        val text = try {
            client.newCall(req).execute().use { r ->
                val t = r.body?.string().orEmpty()
                note("POST fetch-video url=$url -> ${r.code}, ${t.length} B: ${t.replace(Regex("\\s+"), " ").take(300)}")
                if (!r.isSuccessful) {
                    val why = runCatching { JSONObject(t).let { it.optString("error").ifBlank { it.optString("message") } } }.getOrNull().orEmpty()
                    val hint = when {
                        why.contains("expired", true) || why.contains("401") -> "Kunci API layanan playterabox sudah kedaluwarsa. Ini masalah di sisi mereka, bukan di app; coba lagi nanti."
                        why.contains("timeout", true) -> "Layanan playterabox kehabisan waktu saat mengambil link. Coba lagi sebentar lagi."
                        else -> ""
                    }
                    throw TeraboxException("HTTP ${r.code}: " + hint.ifBlank { why.ifBlank { "layanan error" } })
                }
                t
            }
        } catch (e: TeraboxException) { throw e }
        catch (e: IOException) { note("jaringan: ${e.message}"); throw TeraboxException("Nggak bisa menghubungi layanan: ${e.message ?: "jaringan error"}") }

        val j = try { JSONObject(text) } catch (e: Exception) { throw TeraboxException("Balasan layanan bukan JSON") }
        if (j.optString("status") != "success") throw TeraboxException(j.optString("message").ifBlank { "Gagal mengekstrak file." })
        val arr = j.optJSONArray("list") ?: throw TeraboxException("Balasan layanan nggak punya daftar file")
        fun s(o: JSONObject, k: String): String? = o.optString(k, "").takeIf { it.isNotBlank() && it != "null" }
        val files = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            TbFile(
                name = s(o, "name") ?: "File ${i + 1}",
                size = s(o, "size_formatted") ?: "",
                sizeBytes = o.optLong("size", 0L),
                duration = s(o, "duration") ?: "",
                quality = s(o, "quality") ?: "",
                thumbnail = s(o, "thumbnail"),
                downloadLink = s(o, "download_link"),
                normalDlink = s(o, "normal_dlink"),
                fastStreamUrl = s(o, "fast_stream_url"),
                subtitleUrl = s(o, "subtitle_url")
            )
        }
        if (files.isEmpty()) throw TeraboxException("Link ini nggak berisi file")
        TbResult(files, j.optInt("total_files", files.size), j.optInt("total_folders", 0))
    }
}
