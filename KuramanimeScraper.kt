package com.lexiaa.music

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =====================================================================================
//  KURAMANIME SCRAPER (v21.kuramanime.bet) - HTML server-rendered, tema "product__item" (Colorlib Anime):
//   daftar  : .product__item  (h5 a[href=/anime/<id>/<slug>], [data-setbg] sampul, .ep badge episode)
//   home    : /quick/ongoing?order_by=updated  +  /quick/finished?order_by=updated
//   jadwal  : /schedule?scheduled_day=<monday..sunday>
//   detail  : /anime/<id>/<slug>  (.anime__details__title h3, #synopsisField, .anime__details__widget li)
//   episode : daftar di detail, disimpan sebagai HTML di atribut data-content (#episodeLists), link .../episode/<n>
//   cari    : /anime?search=<q>
//  Fetch: OkHttp dulu; kalau ditolak Cloudflare (403/503/429) jatuh ke KuramanimeWebView.fetchHtml().
//  Cache: ConcurrentHashMap + file di cacheDir/kuramanime (cache lama dipakai kalau jaringan gagal).
//  Catatan: selector dibuat dari pola situsnya + scraper Kuramanime lama di AnimeApi.kt; kalau situs ganti tampilan,
//  yang perlu dibenahi cuma fungsi parseXxx di bawah.
// =====================================================================================
object KuramanimeScraper {
    private const val TAG = "KuramaScraper"
    private const val BASE = KuramaConfig.BASE

    private const val TTL_LIST = 10 * 60_000L          // home / cari / jadwal
    private const val TTL_DETAIL = 6 * 3_600_000L      // detail + daftar episode (satu halaman yang sama)

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val gate = Semaphore(3)
    private val mem = ConcurrentHashMap<String, Pair<Long, String>>()
    @Volatile private var dir: File? = null
    @Volatile private var httpSkipUntil = 0L // habis kena Cloudflare: lewati OkHttp sebentar, langsung WebView

    private val ANIME_HREF = Regex("/anime/(\\d+)/([^/?#]+)")
    private val EP_HREF = Regex("/anime/(\\d+)/([^/?#]+)/episode/([^/?#]+)")

    /** Siapkan folder cache disk. Opsional: tanpa ini cache cuma di memori. */
    fun init(ctx: Context) {
        val d = File(ctx.applicationContext.cacheDir, "kuramanime").apply { mkdirs() }
        dir = d
        // rapikan: simpan maksimal 200 file terbaru
        runCatching {
            d.listFiles()?.sortedByDescending { it.lastModified() }?.drop(200)?.forEach { it.delete() }
        }
    }

    // ---------------------------------------------------------------- HTTP

    private class Page(val url: String, val body: String)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun diskFile(url: String): File? = dir?.let { File(it, "kr_" + url.hashCode().toUInt().toString(16) + url.length) }

    private fun looksLikeChallenge(s: String) =
        s.contains("Just a moment", true) || s.contains("cf-browser-verification", true) ||
            s.contains("Enable JavaScript and cookies to continue", true)

    /** GET lewat OkHttp. Throw IOException berpesan jelas kalau gagal. */
    private suspend fun httpGet(url: String): String = gate.withPermit {
        val req = Request.Builder().url(url)
            .header("User-Agent", KuramaConfig.UA)
            .header("Referer", "$BASE/")
            .header("Accept", "text/html,application/xhtml+xml,*/*")
            .header("Accept-Language", "id-ID,id;q=0.9,en;q=0.5")
            .build()
        client.newCall(req).execute().use { r ->
            val s = r.body?.string().orEmpty()
            if (looksLikeChallenge(s) && (r.code == 403 || r.code == 503 || s.length < 20_000)) throw IOException("Kuramanime: diblokir Cloudflare (HTTP ${r.code})")
            if (!r.isSuccessful) throw IOException("Kuramanime HTTP ${r.code} untuk $url")
            if (s.isBlank()) throw IOException("Kuramanime: respons kosong ($url)")
            s
        }
    }

    /** Ambil halaman: cache memori -> cache disk -> OkHttp -> WebView -> cache disk lama. */
    private suspend fun fetch(path: String, ttl: Long): Page = withContext(Dispatchers.IO) {
        val url = if (path.startsWith("http")) path else BASE + path
        val now = System.currentTimeMillis()
        mem[url]?.let { (t, b) -> if (now - t < ttl) return@withContext Page(url, b) }
        val df = diskFile(url)
        if (df != null && df.exists() && now - df.lastModified() < ttl) {
            runCatching { df.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                mem[url] = df.lastModified() to it
                return@withContext Page(url, it)
            }
        }
        val body: String = try {
            if (now < httpSkipUntil) throw IOException("Kuramanime: lewati OkHttp (Cloudflare barusan)")
            httpGet(url)
        } catch (e: IOException) {
            val em = e.message.orEmpty()
            Log.d(TAG, "OkHttp gagal: $em")
            if (em.contains("Cloudflare")) httpSkipUntil = System.currentTimeMillis() + 10 * 60_000L
            // WebView cuma masuk akal kalau ditolak server; timeout/DNS (nggak ada internet) nggak bakal ketolong
            val blocked = em.contains("Cloudflare") || em.contains("HTTP 403") || em.contains("HTTP 503") || em.contains("HTTP 429")
            val viaWeb = if (blocked) KuramanimeWebView.fetchHtml(url) else null
            if (viaWeb != null) {
                Log.d(TAG, "lolos lewat WebView: $url")
                viaWeb
            } else {
                // cache lama lebih baik daripada kosong
                val old = if (df != null && df.exists()) runCatching { df.readText() }.getOrNull() else null
                if (!old.isNullOrBlank()) {
                    Log.d(TAG, "pakai cache lama: $url")
                    return@withContext Page(url, old)
                }
                throw IOException(em + if (blocked) " | WebView: gagal/timeout" else "")
            }
        }
        mem[url] = now to body
        runCatching { df?.writeText(body) }
        Page(url, body)
    }

    private fun doc(p: Page): Document = Jsoup.parse(p.body, BASE + "/")

    // ---------------------------------------------------------------- helper parser

    /** Sampul: data-setbg (tema ini pakai background lazy), cadangan <img>. */
    private fun coverOf(e: Element): String? {
        e.selectFirst("[data-setbg]")?.absUrl("data-setbg")?.takeIf { it.isNotBlank() }?.let { return it }
        val img = (if (e.tagName() == "img") e else e.selectFirst("img")) ?: return null
        for (k in listOf("data-src", "data-lazy-src", "data-original", "src")) {
            val v = img.absUrl(k)
            if (v.isNotBlank() && !v.startsWith("data:")) return v
        }
        return null
    }

    /** Angka episode dari teks seperti "Ep 12", "Episode 3.5", "Ep 12 / 24" (ambil yang setelah kata ep, cadangan: angka pertama). */
    private fun epNumber(text: String): String {
        Regex("(?i)(?:episode|eps?)\\.?\\s*(\\d+(?:\\.\\d+)?)").find(text)?.let { return it.groupValues[1] }
        return Regex("(\\d+(?:\\.\\d+)?)").find(text)?.groupValues?.get(1).orEmpty()
    }

    private fun normStatus(raw: String): String {
        val t = raw.lowercase()
        return when {
            t.contains("selesai") || t.contains("finished") || t.contains("completed") || t.contains("tamat") -> "Completed"
            t.contains("sedang") || t.contains("ongoing") || t.contains("airing") -> "Ongoing"
            else -> raw.trim()
        }
    }

    // ---------------------------------------------------------------- parser

    /** Kartu anime (.product__item) dari halaman daftar. status: isi bawaan kalau halamannya sudah pasti satu jenis. */
    internal fun parseCards(d: Document, status: String = ""): List<KuramaAnime> {
        val out = LinkedHashMap<String, KuramaAnime>()
        for (item in d.select(".product__item")) {
            val a = item.selectFirst("h5 a[href]")?.takeIf { ANIME_HREF.containsMatchIn(it.attr("href")) }
                ?: item.select("a[href]").firstOrNull { ANIME_HREF.containsMatchIn(it.attr("href")) }
                ?: continue
            val m = ANIME_HREF.find(a.attr("href")) ?: continue
            val id = m.groupValues[1]
            val title = (item.selectFirst("h5")?.text() ?: a.attr("title")).trim()
            if (title.isBlank()) continue
            out.putIfAbsent(
                id, KuramaAnime(
                    id = id, slug = m.groupValues[2], title = title, cover = coverOf(item), status = status,
                    latestEp = epNumber(item.selectFirst(".ep span, .ep")?.text().orEmpty())
                )
            )
        }
        return out.values.toList()
    }

    /** Halaman detail anime -> KuramaAnime lengkap. */
    internal fun parseDetail(d: Document, id: String, slug: String): KuramaAnime {
        val title = (d.selectFirst(".anime__details__title h3")?.text()
            ?: d.selectFirst("meta[property=og:title]")?.attr("content")
            ?: d.selectFirst("h1, h3")?.text().orEmpty()).trim()
        if (title.isBlank()) throw IOException("Kuramanime: detail $slug nggak terbaca (struktur halaman berubah?)")

        // widget info: <li><span>Status:</span> Sedang Tayang</li>
        val info = LinkedHashMap<String, String>()
        val genres = ArrayList<String>()
        for (li in d.select(".anime__details__widget li")) {
            val sp = li.selectFirst("span")?.text()?.trim() ?: continue
            val label = sp.trimEnd(':').trim().lowercase()
            val value = li.text().removePrefix(sp).trimStart(':', ' ').trim()
            info.putIfAbsent(label, value)
            if (label.contains("genre")) {
                val links = li.select("a").map { it.text().trim().trimEnd(',') }.filter { it.isNotBlank() }
                genres += links.ifEmpty { value.split(',').map { it.trim() }.filter { it.isNotBlank() } }
            }
        }
        fun field(vararg keys: String): String =
            info.entries.firstOrNull { e -> keys.any { e.key.contains(it) } }?.value.orEmpty()

        val rating = Regex("(\\d+(?:[.,]\\d+)?)").find(field("skor", "score", "rating"))?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        val epCount = Regex("(\\d+)").find(field("episode"))?.groupValues?.get(1)?.toIntOrNull()
            ?: parseEpisodes(d, id, slug).size
        val synopsis = (d.selectFirst("#synopsisField") ?: d.selectFirst(".anime__details__text p"))?.text()?.trim().orEmpty()

        return KuramaAnime(
            id = id, slug = slug, title = title,
            cover = d.selectFirst(".anime__details__pic")?.let { coverOf(it) } ?: d.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() },
            synopsis = synopsis, genres = genres.distinct(), status = normStatus(field("status")),
            rating = rating, episodes = epCount
        )
    }

    /** Daftar episode dari halaman detail (HTML-nya ada di atribut data-content). Urut naik. */
    internal fun parseEpisodes(d: Document, animeId: String, slug: String): List<KuramaEpisode> {
        val links = ArrayList<Element>()
        for (el in d.select("[data-content*=/episode/]")) {
            links += Jsoup.parseBodyFragment(el.attr("data-content"), BASE + "/").select("a[href*=/episode/]")
        }
        if (links.isEmpty()) links += d.select("a[href*=/episode/]")

        val out = LinkedHashMap<String, KuramaEpisode>()
        for (l in links) {
            val m = EP_HREF.find(l.attr("href")) ?: continue
            if (m.groupValues[1] != animeId) continue // buang link anime lain (sidebar / rekomendasi)
            val num = runCatching { URLDecoder.decode(m.groupValues[3], "UTF-8") }.getOrDefault(m.groupValues[3])
            val label = l.text().trim()
            out.putIfAbsent(num, KuramaEpisode(id = "$animeId:$num", number = num, title = label.ifBlank { "Episode $num" }, animeId = animeId, animeSlug = slug))
        }
        return out.values.sortedWith(compareBy({ it.number.toDoubleOrNull() ?: Double.MAX_VALUE }, { it.number }))
    }

    // ---------------------------------------------------------------- publik

    /** Home: sedang tayang (ongoing) lalu selesai tayang (completed), keduanya urut update terbaru. */
    suspend fun home(): List<KuramaAnime> = coroutineScope {
        val jobs = listOf(
            "/quick/ongoing?order_by=updated&page=1" to "Ongoing",
            "/quick/finished?order_by=updated&page=1" to "Completed"
        ).map { (path, st) ->
            async {
                try { parseCards(doc(fetch(path, TTL_LIST)), st) }
                catch (e: IOException) { Log.d(TAG, "home $path gagal: ${e.message}"); null }
            }
        }
        val parts = jobs.awaitAll()
        val all = parts.filterNotNull().flatten().distinctBy { it.id }
        if (all.isNotEmpty()) return@coroutineScope all
        // cadangan: beranda biasa
        val fb = doc(fetch("/", TTL_LIST))
        parseCards(fb).ifEmpty { throw IOException("Kuramanime: daftar home kosong / nggak terbaca (struktur berubah atau diblokir)") }
    }

    /** Jadwal tayang Senin-Minggu (satu request per hari, paralel). Hari yang gagal tampil kosong; semua gagal -> IOException. */
    suspend fun schedule(): List<KuramaSchedule> = coroutineScope {
        val res = KuramaConfig.DAYS.map { (label, param) ->
            async {
                try {
                    val list = parseCards(doc(fetch("/schedule?scheduled_day=$param&page=1", TTL_LIST)), "Ongoing")
                    KuramaSchedule(label, list) to null
                } catch (e: IOException) {
                    Log.d(TAG, "jadwal $label gagal: ${e.message}")
                    KuramaSchedule(label, emptyList()) to e
                }
            }
        }.awaitAll()
        if (res.all { it.second != null }) throw IOException("Kuramanime: jadwal gagal diambil (${res.first().second?.message})")
        if (res.all { it.first.animeList.isEmpty() }) throw IOException("Kuramanime: jadwal kosong / nggak terbaca (cek parameter scheduled_day)")
        res.map { it.first }
    }

    /** Detail lengkap satu anime. */
    suspend fun detail(animeId: String, slug: String): KuramaAnime {
        val p = fetch("/anime/${enc(animeId)}/${enc(slug)}", TTL_DETAIL)
        return parseDetail(doc(p), animeId, slug)
    }

    /** Daftar episode (naik). Pakai halaman detail yang sama, jadi detail()+episodes() cuma satu request. */
    suspend fun episodes(animeId: String, slug: String): List<KuramaEpisode> {
        val p = fetch("/anime/${enc(animeId)}/${enc(slug)}", TTL_DETAIL)
        return parseEpisodes(doc(p), animeId, slug).ifEmpty { throw IOException("Kuramanime: daftar episode $slug kosong / nggak terbaca") }
    }

    /** Anime sedang tayang urut update terbaru, per halaman (buat "Update terbaru" di beranda). */
    suspend fun ongoing(page: Int = 1): List<KuramaAnime> =
        parseCards(doc(fetch("/quick/ongoing?order_by=updated&page=${page.coerceAtLeast(1)}", TTL_LIST)), "Ongoing")

    /** Daftar per genre (slug situs, mis. "slice-of-life"), urut update terbaru. */
    suspend fun genre(slug: String, page: Int = 1): List<KuramaAnime> =
        parseCards(doc(fetch("/properties/genre/${enc(slug)}?order_by=updated&page=${page.coerceAtLeast(1)}", TTL_LIST)))

    /** Cari judul. Query kosong = list kosong. */
    suspend fun search(query: String, page: Int = 1): List<KuramaAnime> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return parseCards(doc(fetch("/anime?search=${enc(q)}&order_by=oldest&page=${page.coerceAtLeast(1)}", TTL_LIST)))
    }
}
