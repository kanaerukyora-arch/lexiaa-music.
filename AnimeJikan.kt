package com.lexiaa.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// =====================================================================================
//  KATALOG ANIME TERBARU (API Jikan = data MyAnimeList, gratis, tanpa kunci).
//  Cuma buat DAFTAR (beranda & jelajah): judul, cover, skor, sinopsis, anime yang lagi tayang musim ini.
//  Videonya tetap dari sumber nonton: waktu dibuka, judulnya dicocokkan ke sumber (API dulu, scraper belakangan)
//  oleh AnimeHub.resolveJikan.
//  Batas Jikan: 3 request/detik & 60/menit, jadi request diberi jeda dan hasilnya di-cache 30 menit.
// =====================================================================================

object Jikan {
    private const val BASE = "https://api.jikan.moe/v4"
    private const val TTL = 30 * 60_000L
    private const val GAP = 450L

    private val gate = Mutex()
    private var lastAt = 0L
    private val mem = ConcurrentHashMap<String, Pair<Long, List<Anime>>>()

    /** feed: pop = paling populer yang lagi tayang | season = musim ini | prev = musim lalu */
    private fun path(feed: String, page: Int): String? = when (feed) {
        "pop" -> "/top/anime?filter=airing&sfw=true&limit=24&page=$page"
        "season" -> "/seasons/now?sfw=true&limit=24&page=$page"
        "top" -> "/top/anime?sfw=true&limit=24&page=$page"
        "movie" -> "/top/anime?type=movie&sfw=true&limit=24&page=$page"
        "soon" -> "/seasons/upcoming?sfw=true&limit=24&page=$page"
        "prev" -> prevSeason().let { (y, s) -> "/seasons/$y/$s?sfw=true&limit=24&page=$page" }
        else -> null
    }

    private fun prevSeason(): Pair<Int, String> {
        val c = Calendar.getInstance()
        val y = c.get(Calendar.YEAR)
        return when (c.get(Calendar.MONTH)) { // 0 = Januari
            in 0..2 -> (y - 1) to "fall"
            in 3..5 -> y to "winter"
            in 6..8 -> y to "spring"
            else -> y to "summer"
        }
    }

    private suspend fun fetch(p: String): String = gate.withLock {
        val wait = lastAt + GAP - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        try { withTimeoutOrNull(12_000) { AnimeHttp.getDirect(BASE + p, "https://jikan.moe/") } ?: throw IOException("Jikan timeout") }
        finally { lastAt = System.currentTimeMillis() }
    }

    suspend fun list(feed: String, page: Int = 1): List<Anime> {
        val p = path(feed, page.coerceAtLeast(1)) ?: return emptyList()
        val now = System.currentTimeMillis()
        mem[p]?.let { (t, l) -> if (now - t < TTL) return l }
        val body = try { fetch(p) } catch (e: CancellationException) { throw e }
        catch (e: IOException) {
            if (e.message?.contains("429") == true) { delay(1300); fetch(p) } else throw e
        }
        val out = parse(JSONObject(body).optJSONArray("data"))
        if (out.isNotEmpty()) mem[p] = now to out
        return out
    }

    private fun parse(arr: JSONArray?): List<Anime> {
        if (arr == null) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<Anime>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val mal = o.optInt("mal_id", 0)
            if (mal <= 0) continue
            val title = o.str("title").ifBlank { o.str("title_english") }
            if (title.isBlank()) continue
            val type = o.str("type")
            if (type.equals("Music", true)) continue
            val id = "jikan:$mal"
            if (!seen.add(id)) continue
            val jpg = o.optJSONObject("images")?.optJSONObject("jpg")
            val cover = jpg?.str("large_image_url").orEmpty().ifBlank { jpg?.str("image_url").orEmpty() }.ifBlank { null }
            val tags = ArrayList<String>()
            if (type.isNotBlank()) tags.add(type)
            o.optJSONArray("genres")?.let { g ->
                for (k in 0 until g.length()) g.optJSONObject(k)?.str("name")?.takeIf { it.isNotBlank() }?.let { tags.add(it) }
            }
            val sc = o.optDouble("score", 0.0)
            val en = o.str("title_english")
            out.add(
                Anime(
                    id = id, title = title, cover = cover,
                    url = o.str("url").ifBlank { "https://myanimelist.net/anime/$mal" },
                    source = JikanSource.ID,
                    desc = o.str("synopsis").replace(Regex("\\s*\\[Written by MAL Rewrite]\\s*"), "").trim(),
                    tags = tags.distinct(),
                    status = when (o.str("status")) { "Currently Airing" -> "Ongoing"; "Finished Airing" -> "Completed"; "Not yet aired" -> "Upcoming"; else -> o.str("status") },
                    score = if (sc > 0.0) String.format(Locale.US, "%.1f", sc) else "",
                    altTitle = if (en.isNotBlank() && !en.equals(title, true)) en else ""
                )
            )
        }
        return out
    }
}

/**
 * Sumber "palsu" khusus metadata: kartu dari Jikan nggak punya episode sendiri. Waktu dibuka, AnimeHub
 * mencocokkan judulnya ke sumber nonton asli (lihat AnimeHub.resolveJikan), jadi sumber ini nggak pernah
 * masuk daftar sumber / pengaturan / pencarian.
 */
object JikanSource : AnimeSource("jikan", "MyAnimeList", listOf("api.jikan.moe")) {
    const val ID = "jikan"
    override val browsable = false
    override suspend fun latest(page: Int): List<Anime> = emptyList()
    override suspend fun search(q: String, page: Int): List<Anime> = emptyList()
    override suspend fun detail(a: Anime): Anime = a
    override suspend fun episodes(a: Anime): List<AEpisode> = emptyList()
    override suspend fun streams(ep: AEpisode, a: Anime): List<AStream> = emptyList()
}
