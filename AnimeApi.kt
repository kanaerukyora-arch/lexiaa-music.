package com.lexiaa.music

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =====================================================================================
//  NONTON ANIME - 16 sumber (lihat AnimeHub.sources), di-parse dari HTML. Video diurai AnimeResolver (AnimeResolver.kt).
//
//  URUTAN PUTAR: sumber API (Animekompi, Anime-Indo; lihat `metered`) DIPRIORITASKAN. Scraper situs cuma cadangan kalau API nggak punya / gagal (AnimeHub.streams).
//  DAFTAR/BERANDA: katalog musim ini dari Jikan (AnimeJikan.kt); judulnya dicocokkan ke sumber nonton waktu dibuka (AnimeHub.resolveJikan).
//
//  CATATAN PENTING
//  - Tidak ada API resmi. Selector di sini ditulis dari pola tema WordPress yang umum dipakai
//    situs-situs ini, BELUM diuji ke situs aslinya. Kalau satu sumber kosong/error, cukup benerin
//    kelas sumbernya di file ini; yang lain nggak ikut kena.
//  - Domain gampang berubah: ganti di daftar `hosts` tiap sumber (host pertama = utama, sisanya cadangan).
//  - Kalau situs balas dengan halaman proteksi anti-bot (Cloudflare "Just a moment", 403), sumbernya
//    ditandai "diblokir" dan dilewati. Aplikasi ini sengaja TIDAK mencoba menembus proteksi itu.
//  - Mematikan satu sumber: Pengaturan di layar Anime (saklar per sumber), atau set `enabled = false`.
// =====================================================================================

// ------------------------------------------------------------------ model

data class Anime(
    val id: String,              // stabil lintas daftar/detail: "<sumber>:<judul-slug>"
    val title: String,
    val cover: String?,
    val url: String,             // halaman seri (/anime/..) atau halaman episode (dari daftar "terbaru")
    val source: String,          // id sumber
    val desc: String = "",
    val tags: List<String> = emptyList(),
    val status: String = "",
    val score: String = "",
    val latestEp: String = "",   // mis. "Ep 12" (dari daftar update terbaru)
    val alts: List<Anime> = emptyList(), // judul yang sama di sumber lain (cadangan kalau sumber utama gagal)
    val altTitle: String = ""    // judul alternatif (mis. Inggris dari Jikan), dipakai buat nyocokin ke sumber nonton
) {
    val sourceName: String get() = AnimeHub.byId(source)?.name ?: source
}

data class AEpisode(val url: String, val num: String, val title: String, val date: String, val source: String = "") {
    val label: String get() = if (num.isNotBlank()) "Eps $num" else "Episode"
}

/**
 * Satu pilihan video. direct = link langsung .m3u8/.mp4 (diputar ExoPlayer di dalam aplikasi);
 * selain itu masih halaman embed mentah yang HARUS diurai dulu oleh AnimeResolver.
 * quality: 0 = otomatis/tidak diketahui, selain itu tinggi video (240/360/480/720/1080).
 * server: nama server (dipakai buat ngelompokin beberapa kualitas milik server yang sama).
 */
data class AStream(
    val label: String, val url: String, val direct: Boolean, val page: Boolean = false,
    val quality: Int = 0, val referer: String = "", val server: String = "", val hls: Boolean = false
)

class AnimeBlockedException(msg: String) : IOException(msg)

// ------------------------------------------------------------------ HTTP

object AnimeHttp {
    const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private const val TTL = 5 * 60_000L

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val gate = Semaphore(10)
    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()

    /** Catatan singkat request terakhir, buat disalin user saat ada yang gagal (tanpa isi halaman) */
    private val logs = java.util.ArrayDeque<String>()
    @Synchronized fun note(s: String) { logs.addLast(s.replace(Regex("(?i)([?&](?:api)?key=)[^&\\s]+"), "$1***").take(300)); while (logs.size > 30) logs.removeFirst() }
    @Synchronized fun dump(): String = logs.joinToString("\n")

    /** ttl = 0 -> nggak pakai cache di sini (pemanggil yang atur, mis. VexoApi) dan URL (yang bisa memuat key) nggak disimpan */
    suspend fun get(url: String, referer: String, ttl: Long = TTL): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (ttl > 0) cache[url]?.let { (t, b) -> if (now - t < ttl) return@withContext b }
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Referer", referer)
            .header("Accept-Language", "id,en;q=0.8").build()
        val body = gate.withPermit { exec(req) }
        if (ttl > 0) cache[url] = now to body
        body
    }

    /**
     * GET tanpa antrean `gate` (10 slot yang dipakai bareng belasan scraper). Buat API ringan (Jikan) yang nggak boleh
     * ikut macet nunggu situs scraper yang lambat / mati (tiap request mereka bisa nahan slot sampai 25 detik).
     */
    suspend fun getDirect(url: String, referer: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Referer", referer)
            .header("Accept-Language", "id,en;q=0.8").build()
        exec(req)
    }

    suspend fun post(url: String, form: Map<String, String>, referer: String): String = withContext(Dispatchers.IO) {
        val fb = FormBody.Builder()
        form.forEach { (k, v) -> fb.add(k, v) }
        val req = Request.Builder().url(url).post(fb.build()).header("User-Agent", UA).header("Referer", referer)
            .header("X-Requested-With", "XMLHttpRequest").build()
        gate.withPermit { exec(req) }
    }

    /** Intip isi sebenarnya sebuah URL "video": (content-type, isi kalau berupa halaman). "error:404" kalau udah mati. */
    suspend fun probe(url: String, referer: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url).header("User-Agent", UA).header("Range", "bytes=0-65535")
        if (referer.isNotBlank()) b.header("Referer", referer)
        gate.withPermit {
            client.newCall(b.build()).execute().use { r ->
                val ct = r.header("Content-Type").orEmpty().lowercase()
                note("probe $url -> ${r.code} $ct")
                if (r.code == 404 || r.code == 410) return@use Pair("error:${r.code}", "")
                val isText = ct.contains("html") || ct.contains("text") || ct.contains("json")
                Pair(ct, if (isText) r.body?.string().orEmpty().take(400_000) else "")
            }
        }
    }

    private fun exec(req: Request): String {
        return client.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            note("${req.method} ${req.url} -> ${r.code}, ${body.length} B, title=" + Regex("(?is)<title[^>]*>(.*?)</title>").find(body)?.groupValues?.get(1)?.trim()?.take(80))
            if (looksBlocked(r.code, body)) throw AnimeBlockedException("Diblokir proteksi anti-bot (HTTP ${r.code})")
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            body
        }
    }

    private fun looksBlocked(code: Int, body: String): Boolean {
        val b = body.take(4000).lowercase()
        val challenge = "just a moment" in b || "cf-chl" in b || "checking your browser" in b || "attention required" in b
        return challenge || ((code == 403 || code == 503) && "cloudflare" in b)
    }
}

// ------------------------------------------------------------------ helper parsing

internal fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

private fun Element.coverUrl(): String? {
    selectFirst("[data-setbg]")?.absUrl("data-setbg")?.takeIf { it.isNotBlank() }?.let { return it }
    val img = (if (tagName() == "img") this else selectFirst("img")) ?: return null
    for (k in listOf("data-src", "data-lazy-src", "data-original", "src")) {
        val v = img.absUrl(k)
        if (v.isNotBlank() && !v.startsWith("data:")) return v
    }
    return null
}

internal fun cleanTitle(t: String): String = collapseDoubled(t
    .replace(Regex("(?i)\\s*(subtitle indonesia|sub indo)\\s*$"), "")
    .replace(Regex("(?i)\\s+(episode|eps?)\\.?\\s*\\d+.*$"), "")
    .replace(Regex("\\s+"), " ").trim())

/** "Tempal: Item no Chikara Tempal: Item no Chikara" -> "Tempal: Item no Chikara" (teks judul kebaca dua kali dari kartu) */
private fun collapseDoubled(t: String): String {
    val w = t.split(" ").filter { it.isNotBlank() }
    if (w.size >= 2 && w.size % 2 == 0) {
        val h = w.size / 2
        if (w.subList(0, h).map { it.lowercase() } == w.subList(h, w.size).map { it.lowercase() }) return w.subList(0, h).joinToString(" ")
    }
    return t
}

internal fun animeKey(src: String, title: String) =
    src + ":" + title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

/** Kunci judul buat nyamain anime yang sama di banyak sumber ("Judul X Sub Indo" == "judul x") */
fun titleKey(t: String): String = collapseDoubled(t).lowercase()
    .replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), " ")
    .replace(Regex("\\b(\\d+)(st|nd|rd|th)\\s+season\\b"), "$1")
    .replace(Regex("\\bseason\\s*(\\d+)\\b"), "$1")
    .replace(Regex("\\bs(\\d{1,2})\\b"), "$1")
    .replace(Regex("\\bpart\\s*(\\d+)\\b"), "$1")
    .replace(Regex("\\bvi\\b"), "6").replace(Regex("\\biv\\b"), "4").replace(Regex("\\biii\\b"), "3").replace(Regex("\\bii\\b"), "2")
    .replace(Regex("(?i)\\b(subtitle indonesia|sub indonesia|sub indo|batch|bd|tv|season|musim|part|cour)\\b"), " ")
    .replace(Regex("(?i)\\b(\\d+)(st|nd|rd|th)\\b"), "$1")
    .replace(Regex("[^a-z0-9]+"), "")

/** Kunci gambar sampul: nama file tanpa ukuran (-300x400) & query, biar cover yang sama dari judul beda ketahuan */
fun coverKey(u: String?): String? {
    if (u.isNullOrBlank()) return null
    val f = u.substringBefore('?').substringAfterLast('/').lowercase()
        .replace(Regex("-\\d+x\\d+(?=\\.)"), "").replace(Regex("\\.(jpe?g|png|webp)$"), "")
    if (Regex("(?i)no-?image|placeholder|default|blank|lazy|loading|logo|poster-?not").containsMatchIn(f)) return null
    return f.takeIf { it.length >= 8 }
}

internal fun epNumOf(text: String): String {
    Regex("(?i)(?:episode|eps?)[\\s._-]*(\\d+(?:\\.\\d+)?)").find(text)?.let { return it.groupValues[1] }
    return Regex("(\\d+(?:\\.\\d+)?)").findAll(text).lastOrNull()?.groupValues?.get(1).orEmpty()
}

/** angka episode dari label seperti "Ep 12" / "Episode 3.5"; -1 kalau nggak ada */
internal fun epVal(label: String): Double =
    if (label.isBlank()) -1.0 else epNumOf(label).toDoubleOrNull() ?: -1.0

internal fun isDirectUrl(u: String) = Regex("(?i)\\.(m3u8|mp4)(\\?|#|$)").containsMatchIn(u)

internal inline fun <T> tryOrNull(block: () -> T): T? =
    try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

internal fun sortEpisodes(list: List<AEpisode>): List<AEpisode> {
    val nums = list.map { it.num.toDoubleOrNull() }
    return if (nums.all { it != null }) list.sortedBy { it.num.toDouble() } else list
}

/** Kumpulin semua kandidat pemutar dari satu halaman episode */
private object StreamX {
    private val directRe = Regex("""https?://[^\s"'<>\\]+?\.(?:m3u8|mp4)(?![A-Za-z0-9_.\-/])(?:\?[^\s"'<>\\]*)?""")
    private val skipHosts = listOf("youtube.com", "youtu.be", "facebook.com", "disqus.com", "google.com/recaptcha")

    private fun b64(v: String): String? =
        tryOrNull { String(Base64.decode(v, Base64.DEFAULT)) }?.takeIf { it.contains('<') }

    fun fromDoc(doc: Document, rawHtml: String, pageUrl: String): List<AStream> {
        val out = LinkedHashMap<String, AStream>()
        fun add(label: String, raw: String?) {
            var u = raw?.trim().orEmpty()
            if (u.isBlank() || u.startsWith("about:") || u.startsWith("javascript") || u.startsWith("data:")) return
            if (u.startsWith("//")) u = "https:$u"
            if (!u.startsWith("http")) u = tryOrNull { java.net.URI(pageUrl).resolve(u).toString() }.orEmpty()
            if (u.isBlank() || skipHosts.any { u.contains(it) }) return
            out.putIfAbsent(u, AStream(label.ifBlank { "Server ${out.size + 1}" }, u, isDirectUrl(u)))
        }
        // dropdown mirror: value = iframe ter-encode base64 (tema Themesia)
        doc.select("select.mirror option[value], select#mirror option[value]").forEach { o ->
            val v = o.attr("value").trim()
            if (v.isEmpty()) return@forEach
            val src = if (v.startsWith("http")) v else b64(v)?.let { h ->
                val f = Jsoup.parseBodyFragment(h)
                f.selectFirst("iframe[src]")?.attr("src")?.takeIf { it.isNotBlank() }
                    ?: f.selectFirst("meta[itemprop=embedUrl]")?.attr("content")
                    ?: f.selectFirst("iframe[data-src]")?.attr("data-src")
            }
            add(o.text().trim(), src)
        }
        // AnimeSail: iframe ter-encode base64 di atribut data-em
        doc.select("option[data-em]").forEach { o ->
            val src = b64(o.attr("data-em").trim())?.let { Jsoup.parseBodyFragment(it).selectFirst("iframe[src]")?.attr("src") }
            add(o.text().trim(), src)
        }
        doc.select("iframe").forEach { f ->
            add(f.attr("title").ifBlank { "" }, f.attr("src").ifBlank { f.attr("data-src") }.ifBlank { f.attr("data-litespeed-src") })
        }
        doc.select("video[src], video source[src]").forEach { v ->
            val size = v.attr("size")
            add(if (size.isNotBlank()) "${size}p" else "Langsung", v.attr("src"))
        }
        directRe.findAll(rawHtml.replace("\\/", "/")).forEach { add("Langsung", it.value) }
        return out.values.sortedBy { if (it.direct) 0 else 1 }
    }

    // Host unduhan yang kemungkinan bisa diurai AnimeResolver jadi video langsung. Mega/GDrive/dll dilewati
    // (nggak bisa diputar ExoPlayer, cuma bikin lambat).
    private val dlHostOk = Regex("(?i)pixeldrain|pdrain|mp4upload|streamtape|strtape|dood|ds2play|streamwish|wishfast|filelions|vidhide|wibufile|blogger|acefile|krakenfiles|mixdrop|filemoon")

    /**
     * Link unduhan per kualitas di halaman episode (sumber utama pilihan 360p/480p/720p/1080p):
     *  - Themesia/Animexin: .soraddlx > .soraurlx (strong = kualitas, a = host), cadangan .dlbox ul li
     *  - Otakudesu: .download ul li (strong = kualitas, a = host)
     */
    fun downloads(doc: Document, pageUrl: String): List<AStream> {
        val out = LinkedHashMap<String, AStream>()
        fun add(host: String, href: String, qLabel: String) {
            var u = href.trim()
            if (u.isBlank() || u.startsWith("javascript") || u.startsWith("#")) return
            if (u.startsWith("//")) u = "https:$u"
            if (!u.startsWith("http")) u = tryOrNull { java.net.URI(pageUrl).resolve(u).toString() }.orEmpty()
            if (u.isBlank()) return
            if (!(dlHostOk.containsMatchIn(host) || dlHostOk.containsMatchIn(u) || isDirectUrl(u))) return
            val q = qualityOfText(qLabel)
            val label = (host.ifBlank { "Unduh" } + if (q > 0) " ${q}p" else "").trim()
            out.putIfAbsent(u, AStream(label, u, isDirectUrl(u), quality = q))
        }
        doc.select(".soraddlx .soraurlx").forEach { b ->
            val q = b.selectFirst("strong")?.text().orEmpty()
            b.select("a[href]").forEach { add(it.text().trim(), it.attr("href"), q) }
        }
        doc.select(".download ul li, .dlbox ul li").forEach { li ->
            val q = li.selectFirst("strong")?.text().orEmpty()
            li.select("a[href]").forEach { add(it.text().trim(), it.attr("href"), q) }
        }
        return out.values.toList()
    }

    /** Samehadaku-style: tombol server di-load lewat admin-ajax (action=player_ajax) */
    suspend fun ajax(doc: Document, base: String, referer: String): List<AStream> {
        val opts = doc.select("[data-post][data-nume]")
        val out = ArrayList<AStream>()
        for (o in opts.take(8)) {
            val html = tryOrNull {
                AnimeHttp.post(
                    "$base/wp-admin/admin-ajax.php",
                    mapOf("action" to "player_ajax", "post" to o.attr("data-post"), "nume" to o.attr("data-nume"), "type" to o.attr("data-type").ifBlank { "schtml" }),
                    referer
                )
            } ?: continue
            val frag = Jsoup.parseBodyFragment(html)
            val src = frag.selectFirst("iframe[src]")?.attr("src") ?: frag.selectFirst("video source[src], video[src]")?.attr("src") ?: continue
            val u = if (src.startsWith("//")) "https:$src" else src
            if (u.startsWith("http")) out.add(AStream(o.text().trim().ifBlank { "Server ${out.size + 1}" }, u, isDirectUrl(u)))
        }
        return out
    }
}

// =====================================================================================
//  KELAS DASAR SUMBER
// =====================================================================================

abstract class AnimeSource(val id: String, val name: String, val hosts: List<String>, val adult: Boolean = false) {
    @Volatile var enabled = true
    val base: String get() = "https://${hosts.first()}"

    abstract suspend fun latest(page: Int): List<Anime>
    abstract suspend fun search(q: String, page: Int): List<Anime>
    abstract suspend fun detail(a: Anime): Anime
    abstract suspend fun episodes(a: Anime): List<AEpisode>

    /** false = nggak ikut daftar/cari/genre gabungan (hemat kuota API); cuma jadi cadangan stream atau kalau dipilih langsung */
    open val browsable: Boolean get() = true
    /** true = sumber API berkuota: dilewati waktu cari kualitas tambahan (gatherAll), tetap dipakai sebagai cadangan kalau sumber asal gagal */
    open val metered: Boolean get() = false
    /** Sumber tanpa cari/daftar episode: bikin stream langsung dari judul + nomor episode. null = pakai alur biasa (cari -> episode -> stream). */
    open suspend fun streamsByTitle(title: String, epNum: String): List<AStream>? = null

    /** Daftar anime per genre (slug kecil-strip, mis. "slice-of-life"). Sumber yang nggak punya halaman genre: kosong. */
    open suspend fun genre(slug: String, page: Int): List<Anime> = emptyList()

    /** Daftar server buat satu episode. Default: baca iframe/video/link langsung di halaman episodenya. */
    open suspend fun streams(ep: AEpisode, a: Anime): List<AStream> {
        val (d, html) = docRaw(ep.url)
        val fromPage = StreamX.fromDoc(d, html, ep.url)
        val ajax = StreamX.ajax(d, base, ep.url)
        val all = (ajax + fromPage + StreamX.downloads(d, ep.url)).distinctBy { it.url }.sortedBy { if (it.direct) 0 else 1 }
        AnimeHttp.note("streams ${ep.url}: iframe=${d.select("iframe").size} mirror=${d.select("select.mirror option").size} ajaxOpts=${d.select("[data-post][data-nume]").size} video=${d.select("video").size} -> ${all.size} kandidat (${all.count { it.direct }} langsung)")
        return all
    }

    protected suspend fun docRaw(pathOrUrl: String): Pair<Document, String> {
        val abs = pathOrUrl.startsWith("http")
        val candidates = if (abs) listOf(pathOrUrl) else hosts.map { "https://$it$pathOrUrl" }
        var last: Exception? = null
        for (u in candidates) {
            try {
                val origin = u.substringBefore("://") + "://" + u.substringAfter("://").substringBefore("/") + "/"
                val html = AnimeHttp.get(u, origin)
                return Jsoup.parse(html, u) to html
            } catch (e: CancellationException) { throw e } catch (e: Exception) { last = e }
        }
        throw last ?: IOException("Tidak ada host")
    }

    protected suspend fun doc(pathOrUrl: String): Document = docRaw(pathOrUrl).first

    protected fun card(source: String, title: String, url: String, cover: String?, ep: String = ""): Anime? {
        val t = cleanTitle(title)
        if (t.isBlank() || url.isBlank()) return null
        return Anime(animeKey(source, t), t, cover, url, source, latestEp = ep)
    }
}

// =====================================================================================
//  THEMESIA / ANIMESTREAM (tema WordPress) - dipakai Samehadaku & Anoboy
// =====================================================================================

open class ThemesiaSource(id: String, name: String, hosts: List<String>, adult: Boolean = false) : AnimeSource(id, name, hosts, adult) {

    protected fun parseCards(doc: Document): List<Anime> {
        val out = LinkedHashMap<String, Anime>()
        for (e in doc.select("article.bs, .listupd .bs, .bsx, .animposx, .post-show li, .animepost, .listupd article")) {
            val a = e.selectFirst("a[href]") ?: continue
            val url = a.absUrl("href")
            val raw = e.selectFirst(".tt h2, .tt, .data .title h2, .dtla h2, h2.entry-title, h2, h3")?.text().orEmpty()
                .ifBlank { a.attr("title") }.ifBlank { e.selectFirst("img")?.attr("alt").orEmpty() }
            val epText = e.selectFirst(".epx, .epz, .dtla .lftinfo, .ep")?.text().orEmpty()
            val ep = epNumOf(epText.ifBlank { if (url.contains("episode")) e.text() else "" })
            val c = card(id, raw, url, e.coverUrl(), if (ep.isNotBlank()) "Ep $ep" else "") ?: continue
            out.putIfAbsent(c.id, c)
        }
        if (out.isEmpty()) return parseGeneric(doc)
        return out.values.toList()
    }

    /**
     * Cadangan kalau tema situs beda dari yang umum: ambil tiap blok yang punya link + gambar + judul.
     * Cuma link ke host yang sama dan bukan halaman navigasi (kategori, tag, page, dll).
     */
    protected fun parseGeneric(doc: Document): List<Anime> {
        val out = LinkedHashMap<String, Anime>()
        val host = doc.location().substringAfter("://").substringBefore('/')
        val skip = Regex("(?i)/(category|tag|genre|genres|page|author|wp-|feed|search|contact|dmca|privacy|about|hentai-list|list)(/|$|\\?)")
        for (e in doc.select("article, .eropost, .post, .item, .card, li")) {
            val img = e.selectFirst("img") ?: continue
            val a = e.select("a[href]").firstOrNull { l ->
                val u = l.absUrl("href")
                u.contains(host) && !skip.containsMatchIn(u.substringAfter(host)) && u.substringAfter(host).trim('/').isNotEmpty()
            } ?: continue
            val raw = e.selectFirst("h1, h2, h3, h4, .title, .tt")?.text().orEmpty()
                .ifBlank { a.attr("title") }.ifBlank { img.attr("alt") }.ifBlank { a.text() }
            val ep = epNumOf(if (a.absUrl("href").contains("episode", true)) raw else "")
            val c = card(id, raw, a.absUrl("href"), e.coverUrl(), if (ep.isNotBlank()) "Ep $ep" else "") ?: continue
            out.putIfAbsent(c.id, c)
        }
        return out.values.toList()
    }

    override suspend fun latest(page: Int): List<Anime> {
        // "ongoing" dulu supaya anime yang udah tamat lama nggak ikut naik ke atas gara-gara halamannya diedit ulang
        val tries = if (page <= 1) listOf("/anime/?status=ongoing&type=&order=update", "/anime/?status=&type=&order=update")
        else listOf(
            "/anime/?status=ongoing&type=&order=update&page=$page", "/anime/page/$page/?status=ongoing&type=&order=update",
            "/anime/?status=&type=&order=update&page=$page", "/anime/page/$page/?status=&type=&order=update"
        )
        for (u in tries) {
            val r = tryOrNull { parseCards(doc(u)) }.orEmpty()
            if (r.isNotEmpty()) return r
        }
        return parseCards(doc(if (page <= 1) "/" else "/page/$page/"))
    }

    override suspend fun search(q: String, page: Int): List<Anime> =
        parseCards(doc(if (page <= 1) "/?s=${enc(q)}" else "/page/$page/?s=${enc(q)}"))

    override suspend fun genre(slug: String, page: Int): List<Anime> {
        val pg = if (page <= 1) "" else "page/$page/"
        for (base in listOf("/genres/$slug/", "/genre/$slug/")) {
            val r = tryOrNull { parseCards(doc(base + pg)) }.orEmpty()
            if (r.isNotEmpty()) return r
        }
        return emptyList()
    }

    /** Halaman seri: kalau yang dikasih halaman episode, cari link "semua episode"-nya dulu */
    private suspend fun series(a: Anime): Document {
        val d = doc(a.url)
        if (a.url.contains("/anime/")) return d
        val link = d.select(".nvs.nvsc a[href], .det a[href*=/anime/], a[href*=/anime/]")
            .map { it.absUrl("href") }.firstOrNull { it.contains("/anime/") && !it.contains("/anime/?") && it != a.url }
        return if (link != null) doc(link) else d
    }

    override suspend fun detail(a: Anime): Anime {
        val d = series(a)
        val title = d.selectFirst("h1.entry-title, .infox h1, h1")?.text()?.let { cleanTitle(it) }.orEmpty().ifBlank { a.title }
        val desc = d.selectFirst(".entry-content[itemprop=description], .synp .entry-content, .desc, .sinopsis, .entry-content")?.text().orEmpty()
        val tags = d.select(".genxed a, .genre-info a, .mgen a, .spe a[href*=genre]").map { it.text().trim() }.filter { it.isNotBlank() }.distinct()
        val status = d.select(".spe span, .infox .spe span").firstOrNull { it.text().contains("Status", true) }?.text()
            ?.substringAfter(":")?.trim().orEmpty()
        val score = d.selectFirst(".rating strong, .rating .num, [itemprop=ratingValue]")?.text()?.replace(Regex("[^0-9.]"), "").orEmpty()
        val cover = d.selectFirst(".thumb, .ime, .infoanime .thumb")?.coverUrl() ?: a.cover
        return a.copy(title = title, desc = desc, tags = tags, status = status, score = score, cover = cover ?: a.cover)
    }

    override suspend fun episodes(a: Anime): List<AEpisode> {
        val d = series(a)
        var links = d.select(".eplister ul li a[href], .lstepsiode li a[href], .episodelist li a[href], #daftarepisode li a[href], ul.daftar li a[href], .bixbox.bxcl ul li a[href], .list_eps_stream li a[href], .episode-list a[href]")
        if (links.isEmpty()) links = d.select("a[href*=-episode-]")
        val out = LinkedHashMap<String, AEpisode>()
        for (l in links) {
            val url = l.absUrl("href"); if (url.isBlank()) continue
            val num = l.selectFirst(".epl-num")?.text()?.trim().orEmpty().ifBlank { epNumOf(l.text() + " " + url.substringAfterLast('/', url)) }
            val title = l.selectFirst(".epl-title")?.text()?.trim().orEmpty()
            val date = l.selectFirst(".epl-date")?.text()?.trim().orEmpty()
            out.putIfAbsent(url, AEpisode(url, num, title, date))
        }
        return sortEpisodes(out.values.toList())
    }
}

object Samehadaku : ThemesiaSource("samehadaku", "Samehadaku", listOf("samehadaku.li", "v2.samehadaku.how"))

object Anoboy : ThemesiaSource("anoboy", "Anoboy", listOf("anoboy.be"))

// =====================================================================================
//  OTAKUDESU
// =====================================================================================

object Otakudesu : AnimeSource("otakudesu", "Otakudesu", listOf("otakudesu.show", "otakudesu.blog", "otakudesu.cloud", "otakudesu.io")) {

    private fun parseVenz(doc: Document): List<Anime> {
        val out = LinkedHashMap<String, Anime>()
        for (e in doc.select(".venz ul li, ul.chivsrc li")) {
            val a = e.selectFirst("a[href]") ?: continue
            val title = e.selectFirst(".jdlflm, h2 a, h2")?.text().orEmpty().ifBlank { a.attr("title") }
            val ep = epNumOf(e.selectFirst(".epz")?.text().orEmpty())
            val c = card(id, title, a.absUrl("href"), e.coverUrl(), if (ep.isNotBlank()) "Ep $ep" else "") ?: continue
            out.putIfAbsent(c.id, c)
        }
        return out.values.toList()
    }

    override suspend fun latest(page: Int) = parseVenz(doc(if (page <= 1) "/ongoing-anime/" else "/ongoing-anime/page/$page/"))

    override suspend fun genre(slug: String, page: Int): List<Anime> {
        val d = doc(if (page <= 1) "/genres/$slug/" else "/genres/$slug/page/$page/")
        val out = LinkedHashMap<String, Anime>()
        for (e in d.select(".col-anime")) {
            val a = e.selectFirst("a[href]") ?: continue
            val title = e.selectFirst(".col-anime-title, a")?.text().orEmpty()
            val c = card(id, title, a.absUrl("href"), e.coverUrl()) ?: continue
            out.putIfAbsent(c.id, c)
        }
        return if (out.isNotEmpty()) out.values.toList() else parseVenz(d)
    }

    override suspend fun search(q: String, page: Int): List<Anime> =
        if (page > 1) emptyList() else parseVenz(doc("/?s=${enc(q)}&post_type=anime"))

    private suspend fun series(a: Anime): Document {
        val d = doc(a.url)
        if (a.url.contains("/anime/")) return d
        val link = d.select("a[href*=/anime/]").map { it.absUrl("href") }.firstOrNull { it.contains("/anime/") }
        return if (link != null) doc(link) else d
    }

    override suspend fun detail(a: Anime): Anime {
        val d = series(a)
        val info = d.select(".infozingle p").associate { p ->
            p.text().substringBefore(":").trim().lowercase() to p.text().substringAfter(":", "").trim()
        }
        val tags = (info["genre"] ?: "").split(",").map { it.trim() }.filter { it.isNotBlank() }
        return a.copy(
            desc = d.selectFirst(".sinopc")?.text().orEmpty(),
            tags = tags,
            status = info["status"].orEmpty(),
            score = info["skor"].orEmpty(),
            cover = d.selectFirst(".fotoanime")?.coverUrl() ?: a.cover
        )
    }

    override suspend fun episodes(a: Anime): List<AEpisode> {
        val d = series(a)
        val out = LinkedHashMap<String, AEpisode>()
        for (l in d.select(".episodelist ul li a[href]")) {
            val url = l.absUrl("href")
            if (!url.contains("/episode/")) continue // lewati "batch"
            val text = l.text()
            out.putIfAbsent(url, AEpisode(url, epNumOf(text), "", l.parent()?.selectFirst(".zeebr")?.text().orEmpty()))
        }
        return sortEpisodes(out.values.toList())
    }

    // Server per kualitas (360p/480p/720p) dimuat lewat ajax ber-nonce. Kode action-nya bisa berubah kalau
    // tema situs diganti; kalau gagal, yang dipakai tetap pemutar default di halaman episode.
    private const val ACT_NONCE = "aa1208d27f29ca340c92c66d1926f13f"
    private const val ACT_PLAYER = "2a3505c93b0035d3f455df82bf976b84"

    override suspend fun streams(ep: AEpisode, a: Anime): List<AStream> {
        val (d, html) = docRaw(ep.url)
        val out = ArrayList<AStream>()
        // ajax HARUS ke host yang sama dengan halaman episode (POST yang kena redirect berubah jadi GET dan gagal)
        val origin = ep.url.substringBefore("://") + "://" + ep.url.substringAfter("://").substringBefore("/")
        val ajaxUrl = "$origin/wp-admin/admin-ajax.php"
        val nonce = tryOrNull { JSONObject(AnimeHttp.post(ajaxUrl, mapOf("action" to ACT_NONCE), ep.url)).optString("data") }.orEmpty()
        if (nonce.isNotBlank()) {
            for (ul in d.select(".mirrorstream ul")) {
                val q = ul.className().filter { it.isDigit() }.toIntOrNull() ?: 0
                for (li in ul.select("li a[data-content]").take(4)) {
                    val meta = tryOrNull { JSONObject(String(Base64.decode(li.attr("data-content"), Base64.DEFAULT))) } ?: continue
                    val res = tryOrNull {
                        AnimeHttp.post(
                            ajaxUrl,
                            mapOf("id" to meta.optString("id"), "i" to meta.optString("i"), "q" to meta.optString("q"), "nonce" to nonce, "action" to ACT_PLAYER),
                            ep.url
                        )
                    } ?: continue
                    val frag = tryOrNull { String(Base64.decode(JSONObject(res).optString("data"), Base64.DEFAULT)) } ?: continue
                    val src = Jsoup.parseBodyFragment(frag).selectFirst("iframe[src]")?.attr("src").orEmpty()
                    if (src.startsWith("http")) out.add(AStream(li.text().trim() + (if (q > 0) " ${q}p" else ""), src, isDirectUrl(src), quality = q))
                }
            }
        }
        val fromPage = StreamX.fromDoc(d, html, ep.url)
        val dl = StreamX.downloads(d, ep.url)
        AnimeHttp.note("otakudesu streams ${ep.url}: ajax=${out.size} halaman=${fromPage.size} unduhan=${dl.size}")
        return (out + fromPage + dl).distinctBy { it.url }
    }
}

// =====================================================================================
//  KURAMANIME  (v21.kuramanime.bet; modul: KuramanimeScraper / KuramanimeWebView / KuramanimeRepository)
// =====================================================================================

/**
 * Adapter ke modul KuramanimeRepository (v21.kuramanime.bet): daftar/detail/episode lewat OkHttp+Jsoup,
 * link video lewat WebView tersembunyi (data-hls-src baru dipasang JS situsnya). Id sumber tetap "kuramanime"
 * supaya pustaka/riwayat lama tidak hilang. WebView di-init di AnimeStore, di-release di MainActivity.onDestroy.
 */
object Kuramanime : AnimeSource("kuramanime", "Kuramanime", listOf("v21.kuramanime.bet")) {
    private val seriesRe = Regex("/anime/(\\d+)/([^/?#]+)")
    private val epRe = Regex("/anime/(\\d+)/([^/?#]+)/episode/([^/?#]+)")

    private fun toA(k: KuramaAnime): Anime? =
        card(this.id, k.title, k.url, k.cover, if (k.latestEp.isNotBlank()) "Ep ${k.latestEp}" else "")?.copy(status = k.status)

    private fun toAs(l: List<KuramaAnime>): List<Anime> = l.mapNotNull { toA(it) }

    /** (id numerik, slug) dari URL halaman seri/episode; URL lama (domain kuramanime.tel dll) tetap terbaca. */
    private fun idsOf(url: String): Pair<String, String> {
        val m = seriesRe.find(url) ?: throw IOException("Kuramanime: URL anime nggak dikenali ($url)")
        return m.groupValues[1] to m.groupValues[2]
    }

    override suspend fun latest(page: Int): List<Anime> = toAs(KuramanimeRepository.latest(page.coerceAtLeast(1)))

    override suspend fun search(q: String, page: Int): List<Anime> = toAs(KuramanimeRepository.search(q, page.coerceAtLeast(1)))

    override suspend fun genre(slug: String, page: Int): List<Anime> = toAs(KuramanimeRepository.genre(slug, page.coerceAtLeast(1)))

    override suspend fun detail(a: Anime): Anime {
        val (aid, slug) = idsOf(a.url)
        val k = KuramanimeRepository.detail(aid, slug)
        return a.copy(
            desc = k.synopsis.ifBlank { a.desc },
            tags = k.genres.ifEmpty { a.tags },
            status = k.status.ifBlank { a.status },
            score = k.rating?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: a.score,
            cover = k.cover ?: a.cover
        )
    }

    override suspend fun episodes(a: Anime): List<AEpisode> {
        val (aid, slug) = idsOf(a.url)
        return sortEpisodes(KuramanimeRepository.episodes(aid, slug).map { AEpisode(url = it.url, num = it.number, title = "", date = "") })
    }

    /** Link m3u8 diambil WebView tersembunyi (sekitar beberapa detik); AnimeResolver lanjut mengurai pilihan kualitasnya. */
    override suspend fun streams(ep: AEpisode, a: Anime): List<AStream> {
        val m = epRe.find(ep.url) ?: throw IOException("Kuramanime: URL episode nggak dikenali (${ep.url})")
        val u = KuramanimeRepository.streamUrl(m.groupValues[1], m.groupValues[2], m.groupValues[3])
            ?: throw IOException("Kuramanime: link video nggak muncul (timeout / ditahan Cloudflare)")
        return listOf(AStream("Kuramanime", u, true, referer = "$base/", server = "Kuramanime", hls = u.contains(".m3u8", true)))
    }
}

// =====================================================================================
//  SUMBER TAMBAHAN (BELUM DIUJI ke situs aslinya)
//  Hampir semuanya tema WordPress yang sama (Themesia/AnimeStream/Animepost), jadi dipakai ulang
//  ThemesiaSource. Kalau domain pindah: ganti `hosts`. Kalau tampilan situsnya beda: benerin kelas itu aja.
// =====================================================================================

object Alqanime : ThemesiaSource("alqanime", "Alqanime", listOf("alqanime.net"))
object Anichin : ThemesiaSource("anichin", "Anichin", listOf("anichin.cafe", "anichin.team"))
object Animasu : ThemesiaSource("animasu", "Animasu", listOf("animasu.cc", "animasu.top"))
object AnimeSail : ThemesiaSource("animesail", "AnimeSail", listOf("animesail.in", "animesail.com"))
object Animexin : ThemesiaSource("animexin", "Animexin", listOf("animexin.top", "animexin.dev", "animexin.vip", "animexin.xyz"))
object Donghub : ThemesiaSource("donghub", "Donghub", listOf("donghub.vip"))
object Dubbindo : ThemesiaSource("dubbindo", "Dubbindo", listOf("dubbindo.site"))
object Kuronime : ThemesiaSource("kuronime", "Kuronime", listOf("kuronime.biz", "kuronime.sbs"))
object Nimegami : ThemesiaSource("nimegami", "Nimegami", listOf("nimegami.id"))
object NontonAnimeID : ThemesiaSource("nontonanimeid", "NontonAnimeID", listOf("nontonanimeid.boats", "s9.nontonanimeid.boats"))
object Winbu : ThemesiaSource("winbu", "Winbu", listOf("winbu.net"))
// Ditambah atas permintaan user. BELUM diuji: struktur situsnya belum pernah dilihat, pakai parser tema umum + cadangan generik.
object Sakunime : ThemesiaSource("sakunime", "Sakunime", listOf("sakunime.com"))

/**
 * ARNIME (arnime.my.id): situs Next.js buatan sendiri, BUKAN tema WordPress. Daftar/detail/episode ada di HTML server:
 *   /terbaru, /anime/{id}, /watch/{id}?ep={n}, /search?genre=Drama
 * Player-nya dimuat sisi klien (situs minta login buat nonton tanpa iklan), jadi video belum tentu kebaca. Belum diuji di HP.
 */
object Arnime : AnimeSource("arnime", "Arnime", listOf("arnime.my.id")) {
    private val statusRe = Regex("(?i)\\b(ONGOING|COMPLETED|FINISHED|WAITING|SERIES|MOVIE|ONA|OVA)\\b")

    private fun coverOf(e: Element): String? {
        val img = e.selectFirst("img") ?: return null
        for (k in listOf("data-src", "src")) {
            val v = img.absUrl(k)
            if (v.isBlank() || v.startsWith("data:")) continue
            // gambar lewat pengoptimal Next: /_next/image?url=<asli>
            if (v.contains("/_next/image")) {
                val q = v.substringAfter("url=", "").substringBefore('&')
                if (q.isNotBlank()) return runCatching { java.net.URLDecoder.decode(q, "UTF-8") }.getOrNull()
            }
            return v
        }
        return null
    }

    private fun parse(d: Document): List<Anime> {
        val out = LinkedHashMap<String, Anime>()
        for (a in d.select("a[href*=/anime/]")) {
            val url = a.absUrl("href")
            if (!Regex("/anime/[^/?#]+$").containsMatchIn(url.substringBefore('?').substringBefore('#'))) continue
            val raw = a.selectFirst("h3, h2, h4, [class*=title]")?.text().orEmpty()
                .ifBlank { a.selectFirst("img")?.attr("alt").orEmpty() }
                .ifBlank { a.text().replace(statusRe, " ").replace(Regex("\\b\\d\\.\\d\\b"), " ").trim() }
            val c = card("arnime", raw, url, coverOf(a)) ?: continue
            out.putIfAbsent(c.id, c)
        }
        return out.values.toList()
    }

    private fun pg(path: String, page: Int) = if (page <= 1) path else path + (if (path.contains('?')) "&" else "?") + "page=$page"

    override suspend fun latest(page: Int): List<Anime> {
        for (p in listOf("/terbaru", "/anime")) {
            val r = tryOrNull { parse(doc(pg(p, page))) }.orEmpty()
            if (r.isNotEmpty()) return r
        }
        return emptyList()
    }

    override suspend fun search(q: String, page: Int): List<Anime> {
        val e = java.net.URLEncoder.encode(q, "UTF-8")
        for (p in listOf("/search?q=$e", "/search?query=$e", "/search?keyword=$e", "/anime?search=$e")) {
            val r = tryOrNull { parse(doc(pg(p, page))) }.orEmpty()
            if (r.isNotEmpty()) return r
        }
        return emptyList()
    }

    override suspend fun genre(slug: String, page: Int): List<Anime> {
        val label = AnimeGenres.list.firstOrNull { it.first == slug }?.second ?: slug.split('-').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        return parse(doc(pg("/search?genre=" + java.net.URLEncoder.encode(label, "UTF-8"), page)))
    }

    override suspend fun detail(a: Anime): Anime {
        val d = doc(a.url)
        val desc = d.selectFirst("meta[name=description]")?.attr("content").orEmpty()
        val tags = d.select("a[href*=genre=]").map { it.text().trim() }.filter { it.isNotBlank() }.distinct()
        val cover = d.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() }
        val st = statusRe.find(d.body().text())?.value.orEmpty()
        return a.copy(desc = desc.ifBlank { a.desc }, tags = tags.ifEmpty { a.tags }, cover = a.cover ?: cover, status = st.ifBlank { a.status })
    }

    override suspend fun episodes(a: Anime): List<AEpisode> {
        val id = a.url.substringBefore('?').trimEnd('/').substringAfterLast('/')
        val out = LinkedHashMap<String, AEpisode>()
        // halaman nonton biasanya lebih lengkap daftar episodenya daripada halaman detail
        for (u in listOf("/watch/$id?ep=1", a.url)) {
            val d = tryOrNull { doc(u) } ?: continue
            for (l in d.select("a[href*=/watch/][href*=ep=]")) {
                val href = l.absUrl("href")
                val n = Regex("[?&]ep=([^&#]+)").find(href)?.groupValues?.get(1).orEmpty()
                if (n.isBlank() || href in out) continue
                out[href] = AEpisode(href, n, "Episode $n", "")
            }
        }
        return out.values.sortedBy { it.num.toDoubleOrNull() ?: 9999.0 }
    }
}

/** 18+ : mati secara bawaan, harus dinyalakan sendiri di Pengaturan anime */
object NekoPoi : ThemesiaSource("nekopoi", "NekoPoi (18+)", listOf("nekopoi.care"), adult = true) {
    // Utama: API Sylvatica (NekoApi). Cadangan: scraping lama (tiap postingan = satu episode) + parser generik.
    private val junkTitle = Regex("(?i)selamat tahun baru|anniversary|mengucapkan|hentai rewind")

    private fun parse(arr: JSONArray?): List<Anime> {
        if (arr == null) return emptyList()
        val out = LinkedHashMap<String, Anime>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.str("url"); val raw = o.str("title")
            if (url.isBlank() || raw.isBlank() || junkTitle.containsMatchIn(raw)) continue
            val t = raw.replace(Regex("(?i)^\\[(new release|uncensored)]\\s*"), "")
            val ep = epNumOf(if (url.contains("episode", true)) t else "")
            val cover = o.str("cover").ifBlank { o.str("image") }.ifBlank { null }
            val tags = o.str("genres").ifBlank { o.optJSONObject("metadata")?.str("Genre").orEmpty() }
                .split(",").map { it.trim() }.filter { it.isNotBlank() }
            val c = card(id, t, url, cover, if (ep.isNotBlank()) "Ep $ep" else "")?.copy(desc = o.str("excerpt"), tags = tags) ?: continue
            out.putIfAbsent(c.id, c)
        }
        return out.values.toList()
    }

    // ---- layar NekoPoi sendiri (NekoUi.kt): tab Terbaru / Hentai / 3D / JAV + genre
    private const val PAGE = 30
    private var hentaiCat: List<Anime>? = null
    private var javCat: List<Anime>? = null

    private suspend fun listApi(path: String, params: Map<String, String>): List<Anime> =
        parse(NekoApi.get(path, params, NekoApi.TTL_LIST).optJSONArray("result"))

    private fun ym(u: String?) = Regex("/uploads/(\\d{4})/(\\d{2})/").find(u.orEmpty())?.let { it.groupValues[1] + it.groupValues[2] }.orEmpty()

    /** Katalog lengkap (1 request besar, di-cache): dipecah per halaman di sini. Hentai diurut dari upload terbaru. */
    private suspend fun catalog(kind: String): List<Anime> {
        (if (kind == "hentai") hentaiCat else javCat)?.let { return it }
        val l = withContext(Dispatchers.Default) {
            val r = parse(NekoApi.get(if (kind == "hentai") "nekopoi-hentai-list" else "nekopoi-jav-list", emptyMap(), NekoApi.TTL_CATALOG).optJSONArray("result"))
            if (kind == "hentai") r.sortedByDescending { ym(it.cover) } else r
        }
        if (kind == "hentai") hentaiCat = l else javCat = l
        return l
    }

    private suspend fun catalogPage(kind: String, page: Int): List<Anime> = catalog(kind).drop((page - 1) * PAGE).take(PAGE)

    private suspend fun category(slug: String, page: Int): List<Anime> =
        tryOrNull { listApi("nekopoi-category", mapOf("category" to slug, "page" to page.toString())) }.orEmpty()

    /**
     * Isi layar NekoPoi. genre != null = daftar per genre (genre-detail). kind: latest | hentai | 3d | jav.
     * Slug kategori (hentai, 3d-hentai, jav) ditebak dari struktur situs; kalau API kosong, jatuh ke katalog / pencarian.
     */
    suspend fun feed(kind: String, genre: String?, page: Int): List<Anime> {
        if (genre != null) return listApi("nekopoi-genre-detail", mapOf("genre" to genre, "page" to page.toString()))
        return when (kind) {
            "hentai" -> category("hentai", page).ifEmpty { catalogPage("hentai", page) }
            "jav" -> category("jav", page).ifEmpty { catalogPage("jav", page) }
            "3d" -> category("3d-hentai", page).ifEmpty {
                tryOrNull { listApi("nekopoi-search", mapOf("query" to "3D", "page" to page.toString())) }.orEmpty()
                    .filter { it.title.contains("3D", true) || it.tags.any { t -> t.contains("3D", true) } }
            }
            else -> tryOrNull { listApi("nekopoi-latest", mapOf("page" to page.toString())) }.orEmpty().ifEmpty { legacyLatest(page) }
        }
    }

    override suspend fun latest(page: Int): List<Anime> {
        val api = tryOrNull { parse(NekoApi.get("nekopoi-latest", mapOf("page" to page.toString()), NekoApi.TTL_LIST).optJSONArray("result")) }.orEmpty()
        return api.ifEmpty { legacyLatest(page) }
    }

    override suspend fun search(q: String, page: Int): List<Anime> {
        val api = tryOrNull { parse(NekoApi.get("nekopoi-search", mapOf("query" to q, "page" to page.toString()), NekoApi.TTL_LIST).optJSONArray("result")) }.orEmpty()
        return api.ifEmpty { tryOrNull { super.search(q, page) }.orEmpty() }
    }

    private suspend fun legacyLatest(page: Int): List<Anime> {
        val pg = if (page <= 1) "" else "page/$page/"
        for (path in listOf("/$pg", "/category/hentai/$pg", "/hentai/$pg")) {
            val r = tryOrNull { parseCards(doc(path)) }.orEmpty()
            if (r.isNotEmpty()) return r
        }
        AnimeHttp.note("nekopoi: API & semua halaman daftar kosong / gagal diurai")
        return emptyList()
    }

    private fun isSeries(a: Anime) = a.url.contains("/hentai/")
    private fun slugOf(url: String) = url.substringBefore('?').trimEnd('/').substringAfterLast('/')

    override suspend fun detail(a: Anime): Anime {
        if (!isSeries(a)) return a
        val r = tryOrNull { NekoApi.get("nekopoi-detail", mapOf("slug" to slugOf(a.url)), NekoApi.TTL_DETAIL).optJSONObject("result") } ?: return a
        val md = r.optJSONObject("metadata")
        return a.copy(
            desc = r.str("synopsis").ifBlank { a.desc },
            tags = md?.str("Genre")?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: a.tags,
            status = md?.str("Status").orEmpty().ifBlank { a.status },
            score = md?.str("Skor").orEmpty().ifBlank { a.score },
            cover = r.str("poster").ifBlank { null } ?: a.cover
        )
    }

    override suspend fun episodes(a: Anime): List<AEpisode> {
        if (isSeries(a)) {
            val arr = tryOrNull { NekoApi.get("nekopoi-detail", mapOf("slug" to slugOf(a.url)), NekoApi.TTL_DETAIL).optJSONObject("result")?.optJSONArray("episodes") }
            if (arr != null && arr.length() > 0) {
                val out = ArrayList<AEpisode>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.str("url"); if (u.isBlank()) continue
                    out.add(AEpisode(u, epNumOf(o.str("badge")).ifBlank { epNumOf(o.str("title")) }.ifBlank { (i + 1).toString() }, o.str("title"), o.str("date")))
                }
                if (out.isNotEmpty()) return sortEpisodes(out)
            }
            val r = tryOrNull { super.episodes(a) }.orEmpty()
            if (r.isNotEmpty()) return r
        }
        // halaman yang dibuka memang halaman episode: putar itu sendiri
        return listOf(AEpisode(a.url, epNumOf(a.url.substringAfterLast("episode", a.latestEp)).ifBlank { "1" }, "", ""))
    }

    /** Stream: Sylvatica dulu (url episode apa adanya), lalu API Vexo (slug dari URL), terakhir scraping halaman lama */
    override suspend fun streams(ep: AEpisode, a: Anime): List<AStream> {
        val sy = try { NekoApi.streams(ep.url) } catch (e: CancellationException) { throw e }
            catch (e: Exception) { AnimeHttp.note("sylvatica nekopoi: ${e.message}"); emptyList() }
        if (sy.isNotEmpty()) return sy
        val api = try { VexoApi.nekopoiStreams(ep.url) } catch (e: CancellationException) { throw e }
            catch (e: Exception) { AnimeHttp.note("vexo nekopoi: ${e.message}"); emptyList() }
        if (api.isNotEmpty()) return api
        return super.streams(ep, a)
    }
}

/** Daftar genre buat chip di layar Anime. slug = dipakai di URL situs sumber. */
object AnimeGenres {
    val list: List<Pair<String, String>> = listOf(
        "action" to "Action", "adventure" to "Adventure", "comedy" to "Comedy", "drama" to "Drama",
        "fantasy" to "Fantasy", "romance" to "Romance", "school" to "School", "slice-of-life" to "Slice of Life",
        "sci-fi" to "Sci-Fi", "supernatural" to "Supernatural", "isekai" to "Isekai", "harem" to "Harem",
        "mecha" to "Mecha", "sports" to "Sports", "music" to "Music", "mystery" to "Mystery",
        "horror" to "Horror", "psychological" to "Psychological", "ecchi" to "Ecchi", "shounen" to "Shounen",
        "seinen" to "Seinen", "magic" to "Magic", "demons" to "Demons", "historical" to "Historical"
    )
}

// =====================================================================================
//  HUB: gabung semua sumber
// =====================================================================================

object AnimeHub {
    val sources: List<AnimeSource> = listOf(
        Animekompi, Yanz, AnimeIndo, // sumber API: urutan depan = dicoba di batch pertama saat cari cadangan stream
        Samehadaku, Anoboy, Otakudesu, Kuramanime,
        Alqanime, Anichin, Animasu, AnimeSail, Animexin, Donghub, Dubbindo,
        Kuronime, Nimegami, NontonAnimeID, Winbu, Sakunime, Arnime, NekoPoi
    )

    /** id sumber -> "ok" | "blocked" | "error" (terakhir dicoba). Dipakai UI buat nunjukin status. */
    val status = mutableStateMapOf<String, String>()

    fun byId(id: String): AnimeSource? = sources.firstOrNull { it.id == id } ?: if (id == JikanSource.ID) JikanSource else null

    /** Sumber 18+ cuma muncul kalau dipilih langsung (layar NSFW); nggak pernah nyampur ke daftar umum. */
    private fun pick(only: String?): List<AnimeSource> =
        if (only.isNullOrBlank()) sources.filter { it.enabled && !it.adult && it.browsable } else listOfNotNull(byId(only)).filter { it.enabled }

    /** null = gagal beneran (timeout/error/diblokir); list kosong = sumbernya jalan tapi memang nggak ada hasil */
    private suspend fun <T> guardedN(s: AnimeSource, warnEmpty: Boolean = false, block: suspend () -> List<T>): List<T>? =
        try {
            val r = withTimeoutOrNull(9_000) { block() }
            if (r == null) { status[s.id] = "error"; null }
            else r.also { if (it.isNotEmpty()) status[s.id] = "ok" else if (warnEmpty) status[s.id] = "error" }
        } catch (e: CancellationException) { throw e }
        catch (e: AnimeBlockedException) { status[s.id] = "blocked"; null }
        catch (e: Exception) { status[s.id] = "error"; null }

    private suspend fun <T> guarded(s: AnimeSource, warnEmpty: Boolean = false, block: suspend () -> List<T>): List<T> =
        guardedN(s, warnEmpty, block) ?: emptyList()

    // ---------------- CACHE + KESEHATAN SUMBER ----------------
    // Tiap (sumber, jenis daftar, halaman) disimpan di memori & disk. Masih segar (<8 mnt) = nggak usah ke jaringan.
    // Sumber yang sering gagal "diistirahatkan" sementara (circuit breaker) dan daftarnya diambil dari cache lama,
    // jadi satu situs mati nggak bikin beranda lama atau anime-nya hilang.
    private val hubScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mem = ConcurrentHashMap<String, Pair<Long, List<Anime>>>()
    private var cacheDir: File? = null
    private const val FRESH_MS = 8 * 60_000L
    private const val KEEP_MS = 3 * 24 * 3_600_000L
    private val fails = ConcurrentHashMap<String, Int>()
    private val restUntil = ConcurrentHashMap<String, Long>()

    // Mati otomatis: sumber yang gagal AUTO_OFF_FAILS kali berturut-turut padahal sumber lain baru saja jalan
    // (jadi bukan internet yang putus) dimatikan permanen. Dinyalakan lagi lewat saklar di Pengaturan anime.
    private const val AUTO_OFF_FAILS = 4
    private const val AUTO_OFF_WINDOW_MS = 3 * 60_000L
    @Volatile private var lastRealOk = 0L
    /** diisi AnimeStore: matikan saklar sumber + simpan ke pengaturan */
    @Volatile var onAutoOff: ((String) -> Unit)? = null

    fun initCache(dir: File) {
        if (cacheDir != null) return
        val d = File(dir, "anime_lists").also { it.mkdirs() }
        cacheDir = d
        VexoApi.initCache(dir)
        hubScope.launch { d.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > KEEP_MS) it.delete() } }
    }

    private fun fileOf(key: String): File? {
        val h = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return cacheDir?.let { File(it, h) }
    }

    private fun toJson(l: List<Anime>) = JSONArray().also { arr ->
        l.forEach { a ->
            arr.put(JSONObject().put("i", a.id).put("t", a.title).put("c", a.cover ?: "").put("u", a.url).put("s", a.source).put("d", a.desc).put("e", a.latestEp))
        }
    }

    private fun fromJson(arr: JSONArray): List<Anime> = (0 until arr.length()).mapNotNull { k ->
        val o = arr.optJSONObject(k) ?: return@mapNotNull null
        Anime(o.optString("i"), o.optString("t"), o.optString("c").ifBlank { null }, o.optString("u"), o.optString("s"), o.optString("d"), latestEp = o.optString("e"))
    }

    private fun cacheGet(key: String): Pair<Long, List<Anime>>? {
        mem[key]?.let { return it }
        val f = fileOf(key)?.takeIf { it.exists() } ?: return null
        return try {
            val o = JSONObject(f.readText())
            (o.getLong("t") to fromJson(o.getJSONArray("a"))).also { mem[key] = it }
        } catch (e: Exception) { null }
    }

    private fun cachePut(key: String, l: List<Anime>) {
        val now = System.currentTimeMillis()
        mem[key] = now to l
        val f = fileOf(key) ?: return
        hubScope.launch { try { f.writeText(JSONObject().put("t", now).put("a", toJson(l)).toString()) } catch (_: Exception) {} }
    }

    private fun resting(id: String) = (restUntil[id] ?: 0L) > System.currentTimeMillis()
    private fun markOk(id: String) { fails.remove(id); restUntil.remove(id) }
    private fun markFail(id: String) {
        val n = (fails[id] ?: 0) + 1
        fails[id] = n
        restUntil[id] = System.currentTimeMillis() + minOf(20 * 60_000L, 45_000L shl minOf(n - 1, 6))
        if (n >= AUTO_OFF_FAILS && System.currentTimeMillis() - lastRealOk < AUTO_OFF_WINDOW_MS) {
            val s = byId(id)
            if (s != null && s.enabled && !s.adult && s.browsable) {
                status[id] = "auto"
                onAutoOff?.invoke(id)
            }
        }
    }

    /** Pemakai minta coba ulang semua sumber (mis. habis ganti jaringan) */
    fun resetHealth() { fails.clear(); restUntil.clear() }

    private fun ck(s: AnimeSource, kind: String, key: String, page: Int) = "${s.id}|$kind|$key|$page"

    private suspend fun srcList(s: AnimeSource, kind: String, key: String, page: Int, warn: Boolean, fetch: suspend () -> List<Anime>): List<Anime> {
        val k = ck(s, kind, key, page)
        val c = cacheGet(k)
        val age = c?.let { System.currentTimeMillis() - it.first } ?: Long.MAX_VALUE
        if (c != null && c.second.isNotEmpty() && age < FRESH_MS) return c.second          // masih segar
        if (resting(s.id) && c != null) return c.second                                    // lagi diistirahatkan: pakai yang lama
        val r = guardedN(s, warn && c == null, fetch)
        return when {
            r == null -> { markFail(s.id); c?.second ?: emptyList() }
            r.isNotEmpty() -> { markOk(s.id); lastRealOk = System.currentTimeMillis(); cachePut(k, r); r }
            else -> { markOk(s.id); if (kind == "search") r else (c?.second ?: r) }
        }
    }

    /** Tunggu sumber yang cepat aja: berhenti kalau udah cukup banyak yang jawab; yang telat dipakai cache lamanya */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private suspend fun gather(jobs: List<Pair<AnimeSource, Deferred<List<Anime>>>>, stale: (AnimeSource) -> List<Anime>): List<List<Anime>> {
        val t0 = System.currentTimeMillis()
        while (true) {
            val el = System.currentTimeMillis() - t0
            val done = jobs.count { it.second.isCompleted }
            val ok = jobs.count { d -> d.second.isCompleted && !d.second.isCancelled && runCatching { d.second.getCompleted().isNotEmpty() }.getOrDefault(false) }
            if (done == jobs.size || el >= 9_000 || (ok >= 3 && el >= 3_000) || (ok >= 1 && el >= 6_000)) break
            delay(60)
        }
        return jobs.map { (s, d) ->
            if (d.isCompleted && !d.isCancelled) runCatching { d.getCompleted() }.getOrDefault(emptyList()) else stale(s)
        }
    }

    private suspend fun aggregate(kind: String, key: String, page: Int, srcs: List<AnimeSource>, warn: Boolean, fetch: suspend (AnimeSource) -> List<Anime>): List<Anime> {
        val jobs = srcs.map { s -> s to hubScope.async { srcList(s, kind, key, page, warn) { fetch(s) } } }
        val lists = gather(jobs) { s -> cacheGet(ck(s, kind, key, page))?.second.orEmpty() }
        // semua gagal barengan = kemungkinan besar internet lagi putus, bukan sumbernya: jangan diistirahatkan
        if (srcs.size >= 3 && lists.all { it.isEmpty() }) srcs.forEach { markOk(it.id) }
        return dedupe(interleave(lists))
    }

    /** Isi cache yang ada (tanpa jaringan) biar layar langsung terisi; kosong kalau belum pernah dimuat */
    private fun peek(kind: String, key: String, page: Int, srcs: List<AnimeSource>): List<Anime> =
        dedupe(interleave(srcs.map { cacheGet(ck(it, kind, key, page))?.second.orEmpty() }))
    fun peekLatest(only: String?, page: Int) = peek("latest", "", page, pick(only))
    fun peekGenre(slug: String, page: Int) = peek("genre", slug, page, pick(null))
    fun peekNsfw(page: Int) = peek("nsfw", "", page, sources.filter { it.adult && it.enabled })

    /** Gabung bergiliran antar sumber biar nggak didominasi satu situs */
    private fun <T> interleave(lists: List<List<T>>): List<T> {
        val out = ArrayList<T>()
        var i = 0
        while (lists.any { i < it.size }) { lists.forEach { if (i < it.size) out.add(it[i]) }; i++ }
        return out
    }

    /**
     * Judul yang sama dari banyak sumber digabung jadi SATU kartu. Sumber lain disimpan di `alts`
     * dan dipakai sebagai cadangan kalau sumber utama nggak punya episode / videonya nggak bisa diputar.
     */
    private fun dedupe(list: List<Anime>): List<Anime> {
        val map = LinkedHashMap<String, Anime>()
        val byCover = HashMap<String, String>() // kunci cover -> kunci judul pertama yang memakainya
        for (a in list) {
            var k = titleKey(a.title).ifBlank { a.id }
            val ck = coverKey(a.cover)
            // judul beda tulisan tapi gambar sampulnya sama = anime yang sama
            if (!map.containsKey(k) && ck != null) byCover[ck]?.let { m -> if (map[m]?.source != a.source) k = m } // cover sama dari SUMBER LAIN saja
            if (ck != null) byCover.putIfAbsent(ck, k)
            val cur = map[k]
            if (cur == null) { map[k] = a; continue }
            if (cur.source == a.source || cur.alts.any { it.source == a.source }) continue
            // nomor episode TERBARU yang menang: sumber yang telat (masih "Ep 1") nggak boleh menutupi sumber yang sudah "Ep 2"
            if (epVal(a.latestEp) > epVal(cur.latestEp)) {
                map[k] = a.copy(
                    cover = a.cover ?: cur.cover,
                    alts = listOf(cur.copy(alts = emptyList())) + cur.alts
                )
                continue
            }
            map[k] = cur.copy(
                cover = cur.cover ?: a.cover,
                latestEp = cur.latestEp.ifBlank { a.latestEp },
                alts = cur.alts + a.copy(alts = emptyList())
            )
        }
        return map.values.toList()
    }

    suspend fun search(only: String?, q: String, page: Int): List<Anime> =
        aggregate("search", q.trim().lowercase(), page, pick(only), false) { it.search(q, page) }

    suspend fun latest(only: String?, page: Int): List<Anime> =
        aggregate("latest", "", page, pick(only), page <= 1) { it.latest(page) }

    /** Daftar anime per genre, semua sumber (non-18+) digabung & judul kembar disatukan */
    suspend fun genre(slug: String, page: Int): List<Anime> =
        aggregate("genre", slug, page, pick(null), false) { it.genre(slug, page) }

    /** Layar NSFW: cuma sumber 18+ yang udah dinyalakan user */
    suspend fun nsfw(page: Int): List<Anime> =
        aggregate("nsfw", "", page, sources.filter { it.adult && it.enabled }, page <= 1) { it.latest(page) }

    suspend fun detail(a: Anime): Anime = byId(a.source)?.detail(a) ?: a

    /** Episode dari sumber utama; kalau kosong/error, coba sumber lain untuk judul yang sama (a.alts). */
    /** kalau sumber lain sudah punya episode yang lebih baru dari daftar utama, tambahkan episode yang kurang (nomor sama nggak ditimpa) */
    private suspend fun mergeAhead(base: List<AEpisode>, others: List<Anime>): List<AEpisode> {
        val have = base.mapNotNull { it.num.toDoubleOrNull() }
        val top = have.maxOrNull() ?: return base
        var out = base
        for (o in others) {
            if (epVal(o.latestEp) <= top) continue
            val s = byId(o.source)?.takeIf { it.enabled } ?: continue
            val more = tryOrNull { withTimeoutOrNull(12_000L) { s.episodes(o) } }.orEmpty()
            val known = out.mapNotNull { it.num.toDoubleOrNull() }.toSet()
            val add = more.filter { e -> e.num.toDoubleOrNull()?.let { it > top && it !in known } == true }
                .map { it.copy(source = o.source) }
            if (add.isNotEmpty()) { out = sortEpisodes(out + add); break }
        }
        return out
    }

    suspend fun episodes(a0: Anime): List<AEpisode> {
        // kartu dari Jikan cuma metadata: cocokkan dulu ke sumber nonton (API dulu, scraper belakangan)
        val a = if (a0.source == JikanSource.ID) resolveJikan(a0) ?: throw IOException("Judul ini belum ada di sumber nonton mana pun") else a0
        val chain = listOf(a) + a.alts.filter { byId(it.source)?.enabled == true }
        var lastErr: Exception? = null
        for (c in chain) {
            val s = byId(c.source) ?: continue
            try {
                val r = s.episodes(c)
                if (r.isNotEmpty()) return mergeAhead(r.map { it.copy(source = c.source) }, chain.filter { it !== c })
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { lastErr = e; AnimeHub.status[s.id] = if (e is AnimeBlockedException) "blocked" else "error" }
        }
        lastErr?.let { throw it }
        return emptyList()
    }
    /**
     * Video yang BENAR-BENAR bisa diputar ExoPlayer di aplikasi: halaman episode -> daftar server/embed ->
     * diurai AnimeResolver jadi link langsung (.m3u8/.mp4) lengkap dengan pilihan kualitas.
     * Tidak ada lagi fallback ke halaman web sumber.
     */
    suspend fun streams(ep: AEpisode, a: Anime): List<AStream> {
        val src = byId(ep.source.ifBlank { a.source }) ?: return emptyList()
        // PRIORITAS 1: sumber API (Animekompi, Anime-Indo). Scraper cuma dipakai kalau API nggak punya / gagal.
        if (!src.adult && !src.metered) {
            val viaApi = streamsFromApi(ep, a)
            if (viaApi.isNotEmpty()) return viaApi
        }
        val raw = src.streams(ep, a)
        return AnimeResolver.resolve(raw, ep.url)
    }

    private val apiMiss = ConcurrentHashMap<String, Long>() // url episode -> waktu API nggak nemu (biar nggak diulang terus)
    private const val API_MISS_MS = 10 * 60_000L

    /** Cari episode ini di sumber API saja (cocok judul ketat + nomor episode sama). Kosong = lanjut ke scraper. */
    private suspend fun streamsFromApi(ep: AEpisode, a: Anime): List<AStream> {
        apiMiss[ep.url]?.let { if (System.currentTimeMillis() - it < API_MISS_MS) return emptyList() }
        val names = listOf(a.title, a.altTitle).filter { it.isNotBlank() }.distinct()
        for (s in sources) {
            if (!s.enabled || s.adult || !s.metered) continue // metered = sumber API berkuota
            for (n in names) {
                val r = try { withTimeoutOrNull(25_000) { episodeOn(s, n, ep.num, strict = true) } ?: emptyList() }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { AnimeHttp.note("API ${s.name}: ${e.message}"); emptyList<AStream>() }
                if (r.isNotEmpty()) return r
            }
        }
        apiMiss[ep.url] = System.currentTimeMillis()
        return emptyList()
    }

    private val jikanMatch = ConcurrentHashMap<String, Anime>()

    /** Cari judul MyAnimeList ini di sumber nonton. Sumber API (urutan depan) dicoba duluan, lalu scraper. */
    private suspend fun resolveJikan(a: Anime): Anime? {
        jikanMatch[a.id]?.let { return it }
        val names = listOf(a.title, a.altTitle).filter { it.isNotBlank() }.distinct()
        val pool = sources.filter { it.enabled && !it.adult }
        val hits = ArrayList<Anime>()
        for (chunk in pool.chunked(4)) {
            val found = coroutineScope {
                chunk.map { s ->
                    async {
                        try { withTimeoutOrNull(15_000) { matchOn(s, names) } }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { null }
                    }
                }.awaitAll().filterNotNull()
            }
            hits.addAll(found)
            if (hits.isNotEmpty()) break
        }
        val first = hits.firstOrNull() ?: return null
        val out = first.copy(
            cover = a.cover ?: first.cover,
            desc = a.desc.ifBlank { first.desc }, tags = a.tags.ifEmpty { first.tags },
            status = a.status.ifBlank { first.status }, score = a.score.ifBlank { first.score },
            alts = hits.drop(1).map { it.copy(alts = emptyList()) }
        )
        jikanMatch[a.id] = out
        return out
    }

    private suspend fun matchOn(s: AnimeSource, names: List<String>): Anime? {
        for (n in names) {
            val res = s.search(n, 1)
            val hit = res.firstOrNull { titleKey(it.title) == titleKey(n) } ?: res.firstOrNull { sameTitle(it.title, n) }
                ?: res.firstOrNull { looseTitle(it.title, n) }
            if (hit != null) return hit
        }
        return null
    }

    private fun normTitle(t: String) = t.lowercase().replace(Regex("[^a-z0-9]+"), "")

    private fun sameTitle(a: String, b: String): Boolean {
        val x = normTitle(a); val y = normTitle(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val (s, l) = if (x.length <= y.length) x to y else y to x
        return l.contains(s) && s.length >= l.length * 0.75
    }

    /** Cocok kalau minimal 70% kata judul yang lebih pendek ada di judul satunya */
    private fun looseTitle(a: String, b: String): Boolean {
        fun words(t: String) = t.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 1 }.toSet()
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return false
        val (s, l) = if (x.size <= y.size) x to y else y to x
        return s.count { it in l } >= s.size * 0.7 && s.size >= 2
    }

    private fun sameEp(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        val x = a.toDoubleOrNull(); val y = b.toDoubleOrNull()
        return if (x != null && y != null) x == y else a == b
    }

    /** Ambil video episode `epNum` dari satu anime yang sudah pasti di sumber `s` */
    private suspend fun episodeOnHit(s: AnimeSource, hit: Anime, epNum: String): List<AStream> {
        val eps = s.episodes(hit)
        val e = eps.firstOrNull { sameEp(it.num, epNum) }
        if (e == null) { AnimeHttp.note("${s.name}: ketemu \"${hit.title}\" tapi episode $epNum nggak ada (${eps.size} episode)"); return emptyList() }
        val raw = s.streams(e, hit)
        val res = AnimeResolver.resolve(raw, e.url)
        AnimeHttp.note("${s.name}: ${raw.size} kandidat -> ${res.size} video")
        return res.map { it.copy(server = s.name + " · " + it.server) }
    }

    private suspend fun episodeOn(s: AnimeSource, title: String, epNum: String, strict: Boolean = false): List<AStream> {
        s.streamsByTitle(title, epNum)?.let { raw ->
            val res = AnimeResolver.resolve(raw, "https://${s.hosts.first()}/")
            AnimeHttp.note("${s.name}: ${raw.size} kandidat -> ${res.size} video")
            return res.map { it.copy(server = s.name + " · " + it.server) }
        }
        // judul panjang sering nggak ketemu di pencarian situs lain: coba judul penuh, lalu 4 kata pertama
        val queries = listOf(title, title.split(Regex("[\\s,:]+")).take(4).joinToString(" ")).distinct()
        var hit: Anime? = null
        var seen = 0
        for (q in queries) {
            val hits = tryOrNull { s.search(q, 1) }.orEmpty()
            seen += hits.size
            hit = hits.firstOrNull { titleKey(it.title) == titleKey(title) } ?: hits.firstOrNull { sameTitle(it.title, title) } ?: (if (strict) null else hits.firstOrNull { looseTitle(it.title, title) }) // strict: jangan salah musim
            if (hit != null) break
        }
        if (hit == null) { AnimeHttp.note("${s.name}: $seen hasil cari, judul nggak cocok"); return emptyList() }
        return episodeOnHit(s, hit, epNum)
    }

    /**
     * Sumber asal nggak bisa diputar: coba dulu sumber yang SUDAH ketahuan punya judul ini (a.alts, tanpa cari ulang),
     * baru cari judul + nomor episode yang sama di sumber lain. 4 sumber sekaligus, berhenti di batch pertama yang dapat video.
     */
    suspend fun streamsElsewhere(ep: AEpisode, a0: Anime, gatherAll: Boolean = false): List<AStream> = coroutineScope {
        val a = jikanMatch[a0.id] ?: a0 // kartu Jikan: pakai hasil pencocokan (sumber + cadangannya) kalau sudah ada
        val curId = ep.source.ifBlank { a.source }
        val adult = byId(curId)?.adult ?: false // 18+ cuma dicari di sumber 18+, dan sebaliknya
        val pool = sources.filter { it.enabled && it.id != curId && it.adult == adult }
        val known = (listOf(a) + a.alts).filter { it.source != curId }.mapNotNull { h -> pool.firstOrNull { it.id == h.source }?.let { it to h } }
        val knownIds = known.map { it.first.id }.toSet()

        suspend fun run(jobs: List<suspend () -> List<AStream>>): List<AStream> {
            val acc = ArrayList<AStream>()
            for (chunk in jobs.chunked(4)) {
                val found = chunk.map { j ->
                    async {
                        try { withTimeoutOrNull(40_000) { j() } ?: emptyList() }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { AnimeHttp.note("cari di sumber lain gagal: ${e.message}"); emptyList<AStream>() }
                    }
                }.awaitAll().flatten()
                acc.addAll(found)
                if (acc.isNotEmpty() && !gatherAll) break
            }
            return acc.distinctBy { it.url }
        }

        val first = run(known.map { (s, h) -> suspend { episodeOnHit(s, h, ep.num) } })
        if (first.isNotEmpty() && !gatherAll) return@coroutineScope first
        // gatherAll (cari kualitas lebih tinggi): kalau sumber yang sudah dikenal belum ada yang >=720p, cari di maksimal 8 sumber lain
        if (gatherAll && first.any { it.quality >= 720 }) return@coroutineScope first
        val more = run(pool.filter { it.id !in knownIds && !(gatherAll && it.metered) }.take(if (gatherAll) 8 else Int.MAX_VALUE).map { s -> suspend { episodeOn(s, a.title, ep.num) } })
        (first + more).distinctBy { it.url }
    }
}

// =====================================================================================
//  PENYIMPANAN: pustaka, riwayat, progres, pengaturan sumber
// =====================================================================================

data class AProgress(val epUrl: String, val label: String, val posMs: Long, val durMs: Long, val at: Long)

class AnimeStore private constructor(ctx: Context) {
    companion object {
        @Volatile private var inst: AnimeStore? = null
        fun get(ctx: Context): AnimeStore = inst ?: synchronized(this) { inst ?: AnimeStore(ctx.applicationContext).also { inst = it } }
    }

    private val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    init {
        AnimeHub.initCache(ctx.cacheDir)
        KuramanimeRepository.init(ctx) // cache disk scraper + WebView tersembunyi buat link video Kuramanime
    }

    /** "" = semua sumber */
    var source by mutableStateOf(sp.getString("an_src", "") ?: ""); private set
    fun chooseSource(s: String) { source = s; sp.edit().putString("an_src", s).apply() }

    val enabled = mutableStateMapOf<String, Boolean>()
    fun setEnabled(id: String, on: Boolean) {
        enabled[id] = on
        AnimeHub.byId(id)?.enabled = on
        sp.edit().putBoolean("an_en_$id", on).apply()
        if (on) { sp.edit().remove("an_auto_$id").apply(); if (AnimeHub.status[id] == "auto") AnimeHub.status.remove(id); AnimeHub.resetHealth() }
        if (!on && source == id) chooseSource("")
    }

    /** Kualitas pilihan (0 = otomatis, selain itu 360/480/720/1080). Kalau nggak ada, dipakai yang terdekat. */
    var quality by mutableIntStateOf(sp.getInt("an_quality", 720)); private set
    fun chooseQuality(q: Int) { quality = q; sp.edit().putInt("an_quality", q).apply() }

    /** Sudah konfirmasi 18+ di layar NSFW */
    var nsfwOk by mutableStateOf(sp.getBoolean("an_nsfw_ok", false)); private set
    fun confirmNsfw() {
        nsfwOk = true; sp.edit().putBoolean("an_nsfw_ok", true).apply()
        AnimeHub.sources.filter { it.adult }.forEach { setEnabled(it.id, true) }
    }

    var autoNext by mutableStateOf(sp.getBoolean("an_autonext", true)); private set
    fun chooseAutoNext(b: Boolean) { autoNext = b; sp.edit().putBoolean("an_autonext", b).apply() }

    val library = mutableStateListOf<Anime>()
    val history = mutableStateListOf<Anime>()
    private val progress = HashMap<String, AProgress>()
    private val watched = HashSet<String>()
    var tick by mutableIntStateOf(0); private set

    init {
        // Kuramanime diganti ke domain v21 + WebView: pastikan menyala sekali (dulu mungkin dimatikan karena gagal dimuat)
        if (!sp.contains("an_kurama_v21")) sp.edit().putBoolean("an_en_kuramanime", true).remove("an_auto_kuramanime").putBoolean("an_kurama_v21", true).apply()
        AnimeHub.sources.forEach { s ->
            val on = sp.getBoolean("an_en_${s.id}", !s.adult)
            s.enabled = on; enabled[s.id] = on
            if (!on && sp.getBoolean("an_auto_${s.id}", false)) AnimeHub.status[s.id] = "auto"
        }
        AnimeHub.onAutoOff = { id -> setEnabled(id, false); sp.edit().putBoolean("an_auto_$id", true).apply() }
        loadData()
    }

    /** Muat ulang dari penyimpanan (dipanggil Account setelah data dari cloud masuk) */
    fun reload() { library.clear(); history.clear(); progress.clear(); watched.clear(); loadData(); tick++
        source = sp.getString("an_src", "") ?: ""
        quality = sp.getInt("an_quality", 720)
        autoNext = sp.getBoolean("an_autonext", true)
        AnimeHub.sources.filter { !it.adult }.forEach { s ->
            val on = sp.getBoolean("an_en_${s.id}", true)
            s.enabled = on; enabled[s.id] = on
        }
    }

    private fun loadData() {
        load("an_lib", library)
        load("an_hist", history)
        runCatching {
            val o = JSONObject(sp.getString("an_prog", "{}") ?: "{}")
            o.keys().forEach { k ->
                val v = o.getJSONObject(k)
                progress[k] = AProgress(v.getString("e"), v.optString("l"), v.optLong("p"), v.optLong("d"), v.optLong("at"))
            }
        }
        runCatching { val a = JSONArray(sp.getString("an_watched", "[]") ?: "[]"); for (i in 0 until a.length()) watched.add(a.getString(i)) }
    }

    private fun toJson(m: Anime) = JSONObject().put("id", m.id).put("t", m.title).put("c", m.cover ?: "").put("u", m.url).put("s", m.source)
        .put("d", m.desc.take(600)).put("g", JSONArray(m.tags.take(8))).put("st", m.status).put("sc", m.score)

    private fun fromJson(o: JSONObject) = Anime(
        id = o.getString("id"), title = o.optString("t"), cover = o.optString("c").ifBlank { null }, url = o.optString("u"),
        source = o.optString("s"), desc = o.optString("d"),
        tags = o.optJSONArray("g")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
        status = o.optString("st"), score = o.optString("sc")
    )

    private fun load(key: String, into: MutableList<Anime>) {
        runCatching {
            val a = JSONArray(sp.getString(key, "[]") ?: "[]")
            for (i in 0 until a.length()) into.add(fromJson(a.getJSONObject(i)))
        }
    }

    private fun save(key: String, list: List<Anime>) {
        val a = JSONArray(); list.forEach { a.put(toJson(it)) }
        sp.edit().putString(key, a.toString()).apply()
    }

    fun isSaved(id: String) = library.any { it.id == id }
    fun toggleSaved(m: Anime) {
        val i = library.indexOfFirst { it.id == m.id }
        if (i >= 0) library.removeAt(i) else library.add(0, m)
        save("an_lib", library)
    }

    fun clearHistory() {
        history.clear(); progress.clear()
        sp.edit().remove("an_hist").remove("an_prog").apply()
        tick++
    }

    fun progressOf(animeId: String): AProgress? { tick; return progress[animeId] }
    fun isWatched(epUrl: String): Boolean { tick; return epUrl in watched }

    fun markWatched(epUrl: String) {
        if (watched.add(epUrl)) {
            sp.edit().putString("an_watched", JSONArray(watched.toList().takeLast(2000)).toString()).apply()
            tick++
        }
    }

    /** Simpan posisi tonton; dipanggil berkala dari pemutar */
    fun saveProgress(a: Anime, ep: AEpisode, posMs: Long, durMs: Long) {
        progress[a.id] = AProgress(ep.url, ep.label, posMs, durMs, System.currentTimeMillis())
        val i = history.indexOfFirst { it.id == a.id }
        if (i != 0) { if (i > 0) history.removeAt(i); history.add(0, a); while (history.size > 60) history.removeAt(history.lastIndex); save("an_hist", history) }
        val o = JSONObject()
        progress.entries.sortedByDescending { it.value.at }.take(120).forEach { (k, v) ->
            o.put(k, JSONObject().put("e", v.epUrl).put("l", v.label).put("p", v.posMs).put("d", v.durMs).put("at", v.at))
        }
        sp.edit().putString("an_prog", o.toString()).apply()
        tick++
    }
}
