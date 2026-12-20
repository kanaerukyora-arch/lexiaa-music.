package com.lexiaa.music

import android.util.Base64
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

// =====================================================================================
//  SUMBER ANIME LEWAT API VEXO (vexoapi.site)
//  - Animekompi : cari + detail + episode (cadangan stream utama; 3 request pertama kali, lalu 1 request per episode)
//  - Anime-Indo : stream saja (slug dibangun dari judul + nomor episode), cadangan terakhir
//  - NekoPoi    : stream saja, dipanggil dari NekoPoi.streams() di AnimeApi.kt (gerbang 18+ yang sudah ada)
//
//  KUNCI API: BuildConfig.VEXO_API_KEY (GitHub Secret VEXO_API_KEY). Kosong = semua sumber di sini
//  gagal dengan tenang dan aplikasi lanjut ke sumber lain / scraping lama.
//
//  KUOTA: API ini dibatasi (header x-ratelimit-limit = 100). Karena itu sumber di sini:
//   - TIDAK ikut daftar/pencarian/genre gabungan (browsable = false)
//   - TIDAK dipakai waktu "cari kualitas lebih tinggi" (metered = true)
//   - search & detail di-cache lama (memori + disk), episode cuma 5 menit
//  BELUM DITES LIVE: sandbox pembuat kode nggak bisa akses vexoapi.site. Parser ditulis dari contoh respons
//  yang ada di diskusi. Kalau satu sumber kosong, lihat "Catatan request" (AnimeHttp.dump) - key sudah disensor.
// =====================================================================================

internal fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key).trim()

object VexoApi {
    private const val BASE = "https://vexoapi.site/api/anime"
    const val TTL_LONG = 12 * 3_600_000L   // search & detail
    const val TTL_EP = 5 * 60_000L         // episode (token embed bisa kedaluwarsa)
    private const val KEEP_MS = 3 * 24 * 3_600_000L

    val hasKey: Boolean get() = BuildConfig.VEXO_API_KEY.isNotBlank()

    private var dir: File? = null
    private val mem = ConcurrentHashMap<String, Pair<Long, String>>()

    fun initCache(cacheDir: File) {
        if (dir != null) return
        val d = File(cacheDir, "vexo").also { it.mkdirs() }
        dir = d
        try { d.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > KEEP_MS) it.delete() } } catch (_: Exception) {}
    }

    private fun fileOf(key: String): File? {
        val h = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return dir?.let { File(it, h) }
    }

    /**
     * GET {BASE}/{path}?key=..&params. Hasil JSON yang valid (status success/200 dan ada "data") disimpan sesuai ttl.
     * Error API (mis. "Error fetching ...", "Missing required parameter") dilempar sebagai IOException.
     */
    suspend fun get(path: String, params: Map<String, String> = emptyMap(), ttl: Long, persist: Boolean): JSONObject {
        if (!hasKey) throw IOException("Kunci API Vexo belum dipasang (GitHub Secret VEXO_API_KEY)")
        val ck = path + "?" + params.toSortedMap().entries.joinToString("&") { it.key + "=" + it.value.lowercase() }
        val now = System.currentTimeMillis()
        mem[ck]?.let { (t, b) -> if (now - t < ttl) parse(b)?.let { return it } }
        if (persist) {
            val f = fileOf(ck)?.takeIf { it.exists() && now - it.lastModified() < ttl }
            val b = try { f?.readText() } catch (_: Exception) { null }
            if (b != null) parse(b)?.let { mem[ck] = f!!.lastModified() to b; return it }
        }
        val url = StringBuilder("$BASE/$path?key=").append(enc(BuildConfig.VEXO_API_KEY))
        params.forEach { (k, v) -> url.append('&').append(k).append('=').append(enc(v)) }
        val body = try {
            AnimeHttp.get(url.toString(), "https://vexoapi.site/", ttl = 0L)
        } catch (e: CancellationException) { throw e }
        catch (e: IOException) {
            if (e.message?.contains("429") == true) throw IOException("Kuota API Vexo habis (HTTP 429)")
            throw e
        }
        val json = JSONObject(body)
        val st = json.str("status")
        if ((st != "success" && st != "200") || !json.has("data") || json.isNull("data")) {
            throw IOException(json.str("message").ifBlank { "Respons API tidak berisi data" })
        }
        mem[ck] = now to body
        if (persist) fileOf(ck)?.let { f -> try { f.writeText(body) } catch (_: Exception) {} }
        return json
    }

    private fun parse(b: String): JSONObject? = try { JSONObject(b) } catch (_: Exception) { null }

    /** Link yang bukan video / nggak bisa diputar: widget Discord, shortlink iklan, dll. */
    fun junk(u: String) = Regex("(?i)discord\\.com|ouo\\.io|short\\.ink|shorte\\.st|linkvertise|bit\\.ly").containsMatchIn(u)

    /** NekoPoi: slug episode = segmen terakhir URL halaman (https://nekopoi.care/<slug>/). 1 request per tonton. */
    suspend fun nekopoiStreams(epUrl: String): List<AStream> {
        val slug = epUrl.substringBefore('?').trimEnd('/').substringAfterLast('/')
        if (slug.isBlank()) return emptyList()
        val data = get("nekopoi/episode/$slug", emptyMap(), TTL_EP, false).optJSONObject("data") ?: return emptyList()
        val arr = data.optJSONArray("streams") ?: return emptyList()
        val out = ArrayList<AStream>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val u = o.str("url")
            if (u.isBlank() || !u.startsWith("http") || junk(u)) continue
            out.add(AStream(o.str("server").ifBlank { "Server ${out.size + 1}" }, u, isDirectUrl(u)))
        }
        AnimeHttp.note("vexo nekopoi $slug: ${arr.length()} stream -> ${out.size} kandidat")
        return out
    }
}

// ------------------------------------------------------------------ NekoPoi lewat API Sylvatica (kunci: BuildConfig.SYLVATICA_API_KEY)

class NekoSched(val title: String, val episode: String, val cover: String?, val date: String)

object NekoApi {
    private const val BASE = "https://sylvatica.cloud/api/nsfw"
    const val TTL_LIST = 8 * 60_000L
    const val TTL_DETAIL = 60 * 60_000L
    private const val TTL_STREAM = 5 * 60_000L
    private val mem = ConcurrentHashMap<String, Pair<Long, String>>()

    suspend fun get(path: String, params: Map<String, String>, ttl: Long): JSONObject {
        val key = BuildConfig.SYLVATICA_API_KEY.trim()
        if (key.isBlank()) throw IOException("SYLVATICA_API_KEY belum dipasang di GitHub Secrets")
        val ck = path + "?" + params.toSortedMap().entries.joinToString("&") { it.key + "=" + it.value }
        val now = System.currentTimeMillis()
        mem[ck]?.let { (t, b) -> if (now - t < ttl) return JSONObject(b) }
        val url = (params.entries.map { it.key + "=" + enc(it.value) } + ("apikey=" + enc(key))).joinToString("&", "$BASE/$path?")
        val body = AnimeHttp.get(url, "https://sylvatica.cloud/", ttl = 0L)
        val json = JSONObject(body)
        if (!json.optBoolean("status", false) || !json.has("result") || json.isNull("result")) throw IOException("Respons Sylvatica tidak valid")
        mem[ck] = now to body
        return json
    }

    const val TTL_CATALOG = 6 * 3_600_000L

    /** Jadwal rilis: judul + episode + cover (nggak ada URL, jadi dibuka lewat pencarian judul) */
    suspend fun schedule(): List<NekoSched> {
        val arr = get("nekopoi-schedule", emptyMap(), TTL_CATALOG).optJSONArray("result") ?: return emptyList()
        val out = ArrayList<NekoSched>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val t = o.str("title"); if (t.isBlank()) continue
            out.add(NekoSched(t, o.str("episode"), o.str("cover").ifBlank { o.str("image") }.ifBlank { null }, o.str("releaseDate")))
        }
        return out.asReversed().take(14) // daftar dari API urut lama -> baru; yang paling baru/dekat dulu
    }

    suspend fun streams(epUrl: String): List<AStream> {
        val arr = get("nekopoi-stream", mapOf("url" to epUrl), TTL_STREAM).optJSONObject("result")?.optJSONArray("streams") ?: return emptyList()
        val out = ArrayList<AStream>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val direct = o.str("direct_link")
            val u = direct.ifBlank { o.str("iframe") }
            if (!u.startsWith("http") || VexoApi.junk(u)) continue
            out.add(AStream("Server ${out.size + 1}", u, direct.isNotBlank() || isDirectUrl(u)))
        }
        AnimeHttp.note("sylvatica nekopoi-stream: ${arr.length()} stream -> ${out.size} kandidat")
        return out
    }
}

// ------------------------------------------------------------------ Animekompi

object Animekompi : AnimeSource("animekompi", "Animekompi", listOf("v10.animekompi.sbs")) {
    override val browsable = false
    override val metered = true

    private val twins = ConcurrentHashMap<String, List<String>>() // url episode -> slug lain dengan nomor sama (cadangan)

    private fun slugOf(url: String) = url.substringBefore('?').trimEnd('/').substringAfterLast('/')

    private fun parseAnime(o: JSONObject): Anime? {
        val slug = o.str("slug"); val title = o.str("title")
        if (slug.isBlank() || title.isBlank()) return null
        val cover = o.str("poster").ifBlank { o.str("cover") }.ifBlank { o.str("image") }.ifBlank { null }
        val url = o.str("url").ifBlank { "$base/anime/$slug/" }
        val tags = ArrayList<String>()
        o.str("type").takeIf { it.isNotBlank() }?.let { tags.add(it) }
        o.optJSONArray("genres")?.let { g ->
            for (i in 0 until g.length()) g.optJSONObject(i)?.str("name")?.takeIf { it.isNotBlank() }?.let { tags.add(it) }
        }
        val score = o.opt("rating")?.toString().orEmpty().takeIf { it != "null" && it.isNotBlank() }.orEmpty()
        val a = card(id, title, url, cover) ?: return null
        return a.copy(desc = o.str("synopsis"), tags = tags.distinct(), status = o.str("status"), score = score)
    }

    /** Daftar belum ada endpoint "terbaru" di dokumen API, jadi kosong. Sumber ini dipakai lewat cari & stream. */
    override suspend fun latest(page: Int): List<Anime> = emptyList()

    override suspend fun search(q: String, page: Int): List<Anime> {
        val params = HashMap<String, String>().apply { put("q", q); if (page > 1) put("page", page.toString()) }
        val arr = VexoApi.get("animekompi/search", params, VexoApi.TTL_LONG, true).optJSONArray("data") ?: return emptyList()
        val list = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parseAnime(it) } }
        // hasil campur film & serial (Boruto movie vs series): serial dulu kecuali yang dicari memang film
        val wantMovie = Regex("(?i)\\b(movie|film)\\b").containsMatchIn(q)
        return list.sortedBy { (if (it.tags.contains("Movie")) 1 else 0) xor (if (wantMovie) 1 else 0) }
    }

    /** Endpoint genre cuma ada halaman 1 (nggak ada pagination di contoh responsnya). */
    override suspend fun genre(slug: String, page: Int): List<Anime> {
        if (page > 1) return emptyList()
        val data = VexoApi.get("animekompi/genre-detail/$slug", emptyMap(), VexoApi.TTL_LONG, true).optJSONObject("data") ?: return emptyList()
        val arr = data.optJSONArray("anime") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parseAnime(it) } }
    }

    // detail & daftar episode datang dari SATU endpoint yang sama (di-cache), jadi detail() + episodes() = 1 request
    private suspend fun fetchDetail(a: Anime): JSONObject =
        VexoApi.get("animekompi/detail/${slugOf(a.url)}", emptyMap(), VexoApi.TTL_LONG, true).optJSONObject("data")
            ?: throw IOException("Detail Animekompi kosong")

    override suspend fun detail(a: Anime): Anime {
        val d = fetchDetail(a)
        val tags = ArrayList<String>()
        d.str("type").takeIf { it.isNotBlank() }?.let { tags.add(it) }
        d.optJSONArray("genres")?.let { g ->
            for (i in 0 until g.length()) g.optJSONObject(i)?.str("name")?.takeIf { it.isNotBlank() }?.let { tags.add(it) }
        }
        val score = d.opt("rating")?.toString().orEmpty().takeIf { it != "null" && it.isNotBlank() }.orEmpty()
        return a.copy(
            desc = d.str("synopsis").ifBlank { a.desc }, tags = tags.distinct().ifEmpty { a.tags },
            status = d.str("status").ifBlank { a.status }, score = score.ifBlank { a.score },
            cover = d.str("poster").ifBlank { d.str("cover") }.ifBlank { null } ?: a.cover
        )
    }

    override suspend fun episodes(a: Anime): List<AEpisode> {
        val arr = fetchDetail(a).optJSONArray("episodes") ?: return emptyList()
        val byNum = LinkedHashMap<String, AEpisode>()
        val extra = HashMap<String, MutableList<String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val slug = o.str("slug").ifBlank { slugOf(o.str("url")) }
            if (slug.isBlank()) continue
            val num = o.str("num").ifBlank { epNumOf(slug) }
            // num "0" = paket unduhan batch, bukan episode
            if (num.isBlank() || num.toDoubleOrNull() == 0.0 || slug.contains("batch", true) || o.str("title").startsWith("Download Batch", true)) continue
            // nomor dobel (mis. episode 1 muncul dua kali): ambil yang pertama, sisanya jadi cadangan
            val key = num.toDoubleOrNull()?.toString() ?: num
            val url = o.str("url").ifBlank { "$base/episode/$slug" }
            val first = byNum[key]
            if (first == null) byNum[key] = AEpisode(url, num, o.str("title"), o.str("date").take(10))
            else extra.getOrPut(first.url) { ArrayList() }.add(slug)
        }
        extra.forEach { (u, l) -> twins[u] = l }
        return sortEpisodes(byNum.values.toList())
    }

    override suspend fun streams(ep: AEpisode, a: Anime): List<AStream> {
        val slugs = (listOf(slugOf(ep.url)) + twins[ep.url].orEmpty()).distinct().take(2)
        for (s in slugs) {
            val r = try {
                parseStreams(VexoApi.get("animekompi/episode/$s", emptyMap(), VexoApi.TTL_EP, false))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (e.message?.contains("429") == true) throw e
                AnimeHttp.note("vexo animekompi $s: ${e.message}"); emptyList()
            }
            if (r.isNotEmpty()) return r
        }
        return emptyList()
    }

    private fun parseStreams(json: JSONObject): List<AStream> {
        val d = json.optJSONObject("data") ?: return emptyList()
        val rows = ArrayList<Triple<String, String, String>>() // label, url, kualitas
        fun take(arr: JSONArray?, labelKey: String) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                rows.add(Triple(o.str(labelKey).ifBlank { o.str("name") }, o.str("url"), o.str("quality")))
            }
        }
        take(d.optJSONArray("sources"), "label")
        if (rows.isEmpty()) take(d.optJSONArray("mirrors"), "name")
        if (rows.isEmpty()) d.str("default_iframe").takeIf { it.isNotBlank() }?.let { rows.add(Triple("480p", it, "")) }

        val out = ArrayList<AStream>()
        for ((label, url, qual) in rows) {
            if (!url.startsWith("http") || VexoApi.junk(url)) continue // 1080p = shortlink iklan, dilewati
            val q = qualityOfText(qual.ifBlank { label })
            val name = "Animekompi" + if (q > 0) " ${q}p" else ""
            out.add(AStream(name, url, isDirectUrl(url), quality = q))
            // 720p = berkasdrive.com/streaming/?id=<base64 link mitedrive>: kasih juga link hasil decode sebagai kandidat kedua
            if (url.contains("berkasdrive", true)) {
                val encId = Regex("[?&]id=([^&#]+)").find(url)?.groupValues?.get(1)
                val dec = encId?.let { try { String(Base64.decode(it, Base64.DEFAULT)).trim() } catch (_: Exception) { null } }
                if (dec != null && dec.startsWith("http")) out.add(AStream(name, dec, false, quality = q))
            }
        }
        AnimeHttp.note("vexo animekompi: ${rows.size} sumber -> ${out.size} kandidat (${out.map { it.quality }})")
        return out
    }
}

// ------------------------------------------------------------------ Anime-Indo

/** Cadangan terakhir. API-nya cuma punya endpoint episode (nggak ada cari/daftar), jadi slug dibangun dari judul + nomor. */
object AnimeIndo : AnimeSource("animeindo", "Anime-Indo", listOf("anime-indo.lol")) {
    override val browsable = false
    override val metered = true

    override suspend fun latest(page: Int): List<Anime> = emptyList()
    override suspend fun search(q: String, page: Int): List<Anime> = emptyList()
    override suspend fun detail(a: Anime): Anime = a
    override suspend fun episodes(a: Anime): List<AEpisode> = emptyList()
    override suspend fun streams(ep: AEpisode, a: Anime): List<AStream> = emptyList()

    override suspend fun streamsByTitle(title: String, epNum: String): List<AStream>? {
        val n = epNum.trim().let { if (it.matches(Regex("\\d+"))) it.trimStart('0').ifBlank { "0" } else it }
        val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        if (n.isBlank() || n == "0" || slug.isBlank()) return emptyList()
        val d = VexoApi.get("stream/episode/$slug-episode-$n", emptyMap(), VexoApi.TTL_EP, false).optJSONObject("data") ?: return emptyList()
        val arr = d.optJSONArray("stream_links") ?: return emptyList()
        val out = ArrayList<AStream>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val u = o.str("url")
            if (!u.startsWith("http") || VexoApi.junk(u)) continue
            out.add(AStream(o.str("server").ifBlank { "Server ${out.size + 1}" }, u, isDirectUrl(u)))
        }
        AnimeHttp.note("vexo anime-indo $slug-episode-$n: ${arr.length()} link -> ${out.size} kandidat")
        return out
    }
}
