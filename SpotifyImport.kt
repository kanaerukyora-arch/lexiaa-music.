package com.lexiaa.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Import playlist / album Spotify (yang publik) tanpa login & tanpa API key.
 * Daftar lagu diambil dari halaman embed Spotify (maks sekitar 100 lagu per link), lalu tiap lagu dicari di YouTube Music.
 */
object SpotifyImport {
    private class Track(val title: String, val artist: String, val durationSec: Int)
    class Imported(val name: String, val songs: List<Song>, val missed: Int)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    private val linkRegex = Regex("""open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?(playlist|album)/([A-Za-z0-9]+)""")

    /** (jenis, id) atau null kalau bukan link playlist/album Spotify */
    fun parseLink(text: String): Pair<String, String>? =
        linkRegex.find(text)?.let { it.groupValues[1] to it.groupValues[2] }

    private fun find(n: Any?, key: String): Any? {
        when (n) {
            is JSONObject -> {
                val ks = n.keys()
                while (ks.hasNext()) {
                    val k = ks.next()
                    val v = n.opt(k)
                    if (k == key && v != null && v != JSONObject.NULL) return v
                    find(v, key)?.let { return it }
                }
            }
            is JSONArray -> for (i in 0 until n.length()) find(n.opt(i), key)?.let { return it }
        }
        return null
    }

    /** BLOCKING */
    private fun load(kind: String, id: String): Pair<String, List<Track>> {
        val req = Request.Builder().url("https://open.spotify.com/embed/$kind/$id")
            .header("User-Agent", UA).header("Accept-Language", "en-US,en;q=0.9").build()
        val html = client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Spotify balas HTTP ${r.code} (playlist-nya publik nggak?)")
            r.body?.string() ?: ""
        }
        val m = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?: throw IOException("format halaman Spotify berubah")
        val root = JSONObject(m.groupValues[1])
        val arr = find(root, "trackList") as? JSONArray ?: throw IOException("daftar lagunya nggak kebaca")
        val name = (find(root, "entity") as? JSONObject)?.let { e ->
            e.optString("name").ifBlank { e.optString("title") }
        }?.takeIf { it.isNotBlank() } ?: if (kind == "album") "Album Spotify" else "Playlist Spotify"
        val tracks = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title").trim()
            if (title.isBlank()) return@mapNotNull null
            val artist = o.optString("subtitle").replace('\u00a0', ' ').substringBefore(",").trim()
            Track(title, artist, (o.optLong("duration", 0L) / 1000L).toInt())
        }
        if (tracks.isEmpty()) throw IOException("playlist-nya kosong atau nggak publik")
        return name to tracks
    }

    private fun match(t: Track): Song? {
        val res = Yt.search("${t.title} ${t.artist}".trim())
        if (res.isEmpty()) return null
        if (t.durationSec > 0) res.firstOrNull { Math.abs(it.durationSec - t.durationSec) <= 8 }?.let { return it }
        return res.first()
    }

    /** onProgress(selesai, total) dipanggil di thread utama */
    suspend fun fetchAll(kind: String, id: String, onProgress: (Int, Int) -> Unit): Imported {
        val (name, tracks) = withContext(Dispatchers.IO) { load(kind, id) }
        val total = tracks.size
        withContext(Dispatchers.Main) { onProgress(0, total) }
        val done = AtomicInteger(0)
        val sem = Semaphore(3)
        val songs = coroutineScope {
            tracks.map { t ->
                async(Dispatchers.IO) {
                    val s = sem.withPermit {
                        runCatching { match(t) }.getOrNull() ?: runCatching { match(t) }.getOrNull() // coba lagi sekali
                    }
                    val d = done.incrementAndGet()
                    withContext(Dispatchers.Main) { onProgress(d, total) }
                    s
                }
            }.awaitAll()
        }
        val found = songs.filterNotNull().distinctBy { it.id }
        return Imported(name, found, total - songs.count { it != null })
    }
}
