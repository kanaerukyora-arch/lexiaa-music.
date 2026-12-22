package com.lexiaa.music

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

// =====================================================================================
//  DOJING (dojing.net) - sumber Doujin kedua. Tema WordPress MangaStream, HTML biasa (server-rendered):
//   daftar  : .listupd .bs a[href=/manga/<slug>/]  (img, .tt judul, .epxs "Chapter N", .numscore)
//   detail  : h1.entry-title, .thumb img, .mgen a (genre), .entry-content (sinopsis), #chapterlist li[data-num] a
//   baca    : ts_reader.run({... "sources":[{"images":[...]}]})  atau  #readerarea img
//  Tanpa key, tanpa kuota. ID: manga "dj:dg~<slug>", bab "dj:dg~<slug-bab>" (lewat fasad Doujin).
//  Domain lewat DoH (lihat Doujin.DohDns) karena domain semacam ini sering diblokir DNS provider.
// =====================================================================================

class MsListing(val items: List<Manga>, val hasNext: Boolean)

/** Situs bertema WordPress MangaStream (Dojing, Komiktap): HTML sama, beda host + pola URL bab. */
open class MsSite(val tagId: String, private val host: String, protected val label: String, private val chapterInfix: String, private val seg: String = "manga") {
    private val TAG_ID = tagId
    private val TAG = label
    private val HOST = host
    protected val BASE = "https://$host"
    protected val H1 = 30 * 60_000L
    protected val H6 = 6 * 3_600_000L

    @Volatile var pageSize = 20
    @Volatile private var httpSkipUntil = 0L
    private val gate = Semaphore(3)
    private val mem = ConcurrentHashMap<String, Pair<Long, String>>()

    fun isId(idNoPrefix: String) = idNoPrefix.startsWith(TAG_ID)
    fun slugOfId(id: String) = id.removePrefix(Doujin.PREFIX).removePrefix(TAG_ID)

    // ---------------------------------------------------------------- HTTP

    protected suspend fun fetch(path: String, ttl: Long): Pair<String, String> = withContext(Dispatchers.IO) {
        val url = if (path.startsWith("http")) path else BASE + path
        val now = System.currentTimeMillis()
        mem[url]?.let { (t, b) -> if (now - t < ttl) return@withContext url to b }
        val df = Doujin.dir?.let { File(it, "dg_" + url.hashCode().toUInt().toString(16) + url.length) }
        if (df != null && df.exists() && now - df.lastModified() < ttl) {
            runCatching { df.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { mem[url] = df.lastModified() to it; return@withContext url to it }
        }
        var webErr: String? = null
        val body = try {
            if (System.currentTimeMillis() < httpSkipUntil) throw IOException("$label: lewati OkHttp (ditolak barusan)")
            gate.withPermit {
                Doujin.imageClient.newCall(
                    Request.Builder().url(url).header("User-Agent", Doujin.UA).header("Referer", "$BASE/")
                        .header("Accept", "text/html,application/xhtml+xml,*/*").header("Accept-Language", "id-ID,id;q=0.9,en;q=0.5").build()
                ).execute().use { r ->
                    val s = r.body?.string().orEmpty()
                    if ((r.code == 403 || r.code == 503) && (s.contains("Just a moment", true) || s.contains("cf-browser-verification", true))) throw IOException("$label: diblokir Cloudflare (HTTP ${r.code})")
                    if (!r.isSuccessful) throw IOException("$label HTTP ${r.code} $path")
                    if (s.isBlank()) throw IOException("$label: respons kosong")
                    s
                }
            }
        } catch (e: java.util.concurrent.CancellationException) { throw e }
        catch (e: IOException) {
            val em = e.message ?: ""
            if (em.contains("Cloudflare")) httpSkipUntil = System.currentTimeMillis() + 10 * 60_000L
            val notFound = em.contains("HTTP 404") || em.contains("HTTP 410") // halaman memang nggak ada: WebView nggak bakal menolong
            // Cloudflare / diblokir: buka lewat WebView asli (lolos tantangan) lalu fetch() dari dalam halamannya
            val viaWeb = if (notFound) null else try {
                Doujin.WebApi.get(BASE, url.removePrefix(BASE)).takeIf { !it.contains("<title>Just a moment", true) && it.length > 300 }
            } catch (e2: java.util.concurrent.CancellationException) { throw e2 } catch (e2: Exception) { webErr = e2.message; null }
            if (viaWeb != null) {
                mem[url] = now to viaWeb
                runCatching { df?.writeText(viaWeb) }
                return@withContext url to viaWeb
            }
            val old = if (df != null && df.exists()) runCatching { df.readText() }.getOrNull() else null // cache lama lebih baik daripada kosong
            if (!old.isNullOrBlank()) return@withContext url to old
            throw IOException("${e.message}" + (webErr?.let { " | WebView: $it" } ?: ""))
        }
        mem[url] = now to body
        runCatching { df?.writeText(body) }
        url to body
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    // ---------------------------------------------------------------- parser

    protected fun imgOf(img: Element?): String? {
        if (img == null) return null
        for (k in listOf("data-src", "data-lazy-src", "src")) {
            val v = img.absUrl(k).ifBlank { img.attr(k) }.trim()
            if (v.startsWith("http") && !v.startsWith("data:")) return v
        }
        return null
    }

    private fun mangaSlug(href: String): String? =
        Regex("^/$seg/([^/?#]+)/?$").find(runCatching { java.net.URI(href).path.orEmpty() }.getOrDefault(""))?.groupValues?.get(1)

    private class Card(val manga: Manga, val epLabel: String, val chHref: String = "")

    private fun cardsIn(root: Element): List<Card> {
        val out = ArrayList<Card>()
        for (bs in root.select(".listupd .bs, .bs")) {
            val a = bs.selectFirst("a[href]") ?: continue
            val slug = mangaSlug(a.absUrl("href")) ?: continue
            val title = (bs.selectFirst(".tt")?.text() ?: a.attr("title")).trim()
            if (title.isBlank()) continue
            bs.selectFirst(".numscore")?.text()?.trim()?.replace(',', '.')?.toDoubleOrNull()?.let { Doujin.ratings[Doujin.PREFIX + TAG_ID + slug] = it }
            out.add(Card(Manga(id = Doujin.PREFIX + TAG_ID + slug, title = title, cover = imgOf(bs.selectFirst("img")), origLang = "ja", sourceId = Doujin.SRC), bs.selectFirst(".epxs")?.text()?.trim().orEmpty()))
        }
        for (u in root.select(".utao .uta")) { // gaya "Latest Update": sampul + daftar bab
            val a = u.selectFirst("a.series[href], .imgu a[href]") ?: continue
            val slug = mangaSlug(a.absUrl("href")) ?: continue
            val title = (u.selectFirst(".luf h4")?.text() ?: a.attr("title")).trim()
            if (title.isBlank()) continue
            val ch = u.selectFirst(".luf ul li a")
            out.add(Card(Manga(id = Doujin.PREFIX + TAG_ID + slug, title = title, cover = imgOf(u.selectFirst(".imgu img")), origLang = "ja", sourceId = Doujin.SRC),
                ch?.selectFirst(".eggchap")?.text()?.trim().orEmpty(), ch?.absUrl("href").orEmpty()))
        }
        return out.distinctBy { it.manga.id }
    }

    private fun numOf(label: String): String? = Regex("(\\d+(?:[.,]\\d+)?)").find(label)?.groupValues?.get(1)?.replace(',', '.')

    private fun chapter(slugOrUrl: String, num: String?, mangaId: String, date: String = ""): MChapter {
        val path = runCatching { java.net.URI(slugOrUrl).path.orEmpty() }.getOrDefault(slugOrUrl).trim('/')
        return MChapter(id = Doujin.PREFIX + TAG_ID + path, num = num, vol = null, title = "", lang = "id", group = label, pages = 0, publishAt = date, mangaId = mangaId)
    }

    // ---------------------------------------------------------------- publik

    /** term kosong = semua judul urut update. page mulai dari 1. */
    open suspend fun list(term: String?, page: Int): MsListing {
        val path = when {
            !term.isNullOrBlank() -> if (page > 1) "/page/$page/?s=${enc(term)}" else "/?s=${enc(term)}"
            else -> "/$seg/?page=$page&order=update"
        }
        val (u, body) = try { fetch(path, H1) } catch (e: IOException) {
            if (term.isNullOrBlank()) fetch(if (page > 1) "/page/$page" else "/", H1) else throw e
        }
        val doc = Jsoup.parse(body, u)
        val cards = cardsIn(doc)
        if (cards.isEmpty() && page == 1 && term.isNullOrBlank()) throw IOException("$label: daftar judul nggak terbaca")
        if (page == 1 && cards.size > 5) pageSize = cards.size
        val next = doc.selectFirst("a.next, a[rel=next], .next.page-numbers, .hpage a.r") != null
        return MsListing(cards.map { it.manga }, next)
    }

    /** Filter tipe/genre lewat halaman daftar situsnya (pola tema Themesia). */
    suspend fun filtered(type: String, genre: String, page: Int, order: String = "update"): MsListing {
        val g = if (genre.isBlank()) "" else "&genre%5B%5D=" + genre.lowercase().replace(' ', '-')
        val (u, body) = fetch("/$seg/?page=$page&type=$type&order=$order$g", H1)
        val doc = Jsoup.parse(body, u)
        val next = doc.selectFirst("a.next, a[rel=next], .next.page-numbers, .hpage a.r") != null
        return MsListing(cardsIn(doc).map { it.manga }, next)
    }

    open suspend fun latest(): List<LatestItem> {
        val (u, body) = fetch("/", H1)
        val doc = Jsoup.parse(body, u)
        val sec = doc.select(".bixbox").firstOrNull { val h = it.selectFirst(".releases h2")?.text().orEmpty(); h.contains("Terbaru", true) || h.contains("Latest", true) } ?: doc
        return cardsIn(sec).mapNotNull { c ->
            val n = numOf(c.epLabel) ?: return@mapNotNull null
            if (c.chHref.isNotBlank()) return@mapNotNull LatestItem(c.manga, chapter(c.chHref, n, c.manga.id))
            val slug = c.manga.id.removePrefix(Doujin.PREFIX + TAG_ID)
            // pola URL bab di situs ini: bab 1 = <slug>, bab N = <slug>-N (kalau meleset, pages() mencari lewat daftar bab)
            val chSlug = if (chapterInfix.isEmpty() && n == "1") slug else "$slug-$chapterInfix${n.replace('.', '-')}"
            LatestItem(c.manga, chapter(chSlug, n, c.manga.id))
        }
    }

    open suspend fun detail(m: Manga): Manga {
        val slug = slugOfId(m.id)
        val (u, body) = fetch("/$seg/$slug/", H6)
        val d = Jsoup.parse(body, u)
        d.selectFirst(".num[itemprop=ratingValue], .rating .num")?.text()?.trim()?.replace(',', '.')?.toDoubleOrNull()?.let { Doujin.ratings[m.id] = it }
        val status = d.select(".imptdt").firstOrNull { it.text().startsWith("Status", true) }?.selectFirst("i")?.text().orEmpty()
            .ifBlank { Regex("(Ongoing|Completed|Hiatus|Dropped|Tamat)", RegexOption.IGNORE_CASE).find(d.selectFirst(".seriestucontent, .infox, .main-info")?.text().orEmpty())?.value.orEmpty() }
        return m.copy(
            title = d.selectFirst("h1.entry-title")?.text()?.trim().orEmpty().ifBlank { m.title },
            cover = imgOf(d.selectFirst(".thumb img")) ?: m.cover,
            desc = d.selectFirst(".entry-content[itemprop=description], .entry-content")?.text()?.trim().orEmpty().ifBlank { m.desc },
            tags = d.select(".mgen a, .seriestugenre a").map { it.text().trim() }.filter { it.isNotBlank() }.distinct().take(12).ifEmpty { m.tags },
            status = status.ifBlank { m.status }
        )
    }

    open suspend fun chapters(m: Manga): List<MChapter> {
        val slug = slugOfId(m.id)
        val (u, body) = fetch("/$seg/$slug/", H6)
        val d = Jsoup.parse(body, u)
        val out = ArrayList<MChapter>()
        for (li in d.select("#chapterlist li")) {
            val a = li.selectFirst(".eph-num a[href], a[href]") ?: continue
            val num = li.attr("data-num").ifBlank { numOf(li.selectFirst(".chapternum")?.text().orEmpty()).orEmpty() }.ifBlank { null }
            out.add(chapter(a.absUrl("href"), num, m.id, li.selectFirst(".chapterdate")?.text()?.trim().orEmpty()))
        }
        return if (out.all { it.num?.toDoubleOrNull() != null }) out.sortedBy { it.num!!.toDouble() } else out.asReversed()
    }

    private fun imagesOf(body: String, base: String): List<String> {
        val out = ArrayList<String>()
        val i = body.indexOf("ts_reader.run(")
        if (i >= 0) {
            val st = body.indexOf('{', i)
            if (st > 0) runCatching {
                val o = JSONTokener(body.substring(st)).nextValue() as? JSONObject
                val srcs: JSONArray? = o?.optJSONArray("sources")
                val imgs = srcs?.optJSONObject(0)?.optJSONArray("images")
                if (imgs != null) for (k in 0 until imgs.length()) imgs.optString(k).takeIf { it.startsWith("http") }?.let { out.add(it) }
            }
        }
        if (out.isEmpty()) {
            val d = Jsoup.parse(body, base)
            d.select("#readerarea img").forEach { img -> imgOf(img)?.let { out.add(it) } }
        }
        return out.distinct()
    }

    open suspend fun pages(c: MChapter): List<String> {
        val slug = slugOfId(c.id)
        val first = try {
            val (u, body) = fetch("/$slug/", H6)
            imagesOf(body, u)
        } catch (e: IOException) { Log.w(TAG, "bab $slug: ${e.message}"); emptyList() }
        if (first.isNotEmpty()) return first
        // pola URL meleset: cari lewat daftar bab judulnya
        val series = slug.replace(Regex("-(?:chapter-)?\\d+(?:-\\d+)?$"), "")
        val m = Manga(id = Doujin.PREFIX + TAG_ID + series, title = "", cover = null, origLang = "ja", sourceId = Doujin.SRC)
        val real = chapters(m).firstOrNull { it.num?.toDoubleOrNull() != null && it.num?.toDoubleOrNull() == c.num?.toDoubleOrNull() && it.id != c.id } ?: throw IOException("$label: bab nggak ketemu")
        val (u, body) = fetch("/" + slugOfId(real.id) + "/", H6)
        return imagesOf(body, u).ifEmpty { throw IOException("$label: gambar bab nggak ketemu") }
    }
}

val Dojing = MsSite("dg~", "dojing.net", "Dojing", "")
val Komiktap = MsSite("tp~", "komiktap.info", "Komiktap", "chapter-")
val Komikdewasa = MsSite("kd~", "komikdewasa.art", "KomikDewasa", "chapter-", "komik")
