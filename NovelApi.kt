package com.lexiaa.music

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Model bacaan novel; tiap sumber punya adapter sendiri agar perubahan tema situs tidak merusak sumber lain. */
data class NovelItem(
    val id: String,
    val title: String,
    val url: String,
    val cover: String? = null,
    val synopsis: String = "",
    val author: String = "",
    val genres: List<String> = emptyList(),
    val source: String = "sakura"
)
data class NovelChapter(val title: String, val url: String, val date: String = "", val locked: Boolean = false)
data class NovelText(val title: String, val paragraphs: List<String>, val previous: String? = null, val next: String? = null)

/**
 * SAKURA : sakuranovel.id  (halaman seri di /series/slug/)
 * MEIO   : meionovels.com  (tema Madara, halaman novel di /novel/slug/; filter Jepang = /novel-tag/novel-jepang/)
 * MGNovel dihapus: domainnya sudah tidak merespons (sumber error 404).
 */
enum class NovelSource(val label: String, val base: String, val itemPath: String) {
    SAKURA("SakuraNovel", "https://sakuranovel.id", "/series/"),
    MEIO("MeioNovel", "https://meionovels.com", "/novel/")
}

/** Penanda paragraf berisi ilustrasi: "[[img]]" + url gambar. */
const val NOVEL_IMG = "[[img]]"

/** Slug genre SakuraNovel yang dipakai sebagai filter cepat. */
val NOVEL_GENRES = listOf("action", "adventure", "comedy", "drama", "ecchi", "fantasy", "harem", "martial-arts", "mature", "mystery", "psychological", "romance", "school-life", "sci-fi", "seinen", "shounen", "slice-of-life", "supernatural", "tragedy", "xianxia", "xuanhuan", "wuxia")

private const val NOVEL_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

private val novelHttp = OkHttpClient.Builder()
    .connectTimeout(18, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
    .followRedirects(true).build()

private fun absUrl(base: String, raw: String?): String? = raw?.trim()?.takeIf { it.isNotBlank() && !it.startsWith("data:") && !it.startsWith("javascript:") && it != "#" }?.let {
    runCatching { URL(URL(base), it).toString() }.getOrNull()
}

private fun Element.imgUrl(base: String): String? {
    val img = (if (tagName() == "img") this else selectFirst("img")) ?: return null
    val raw = listOf("data-src", "data-lazy-src", "data-original", "src").map { img.attr(it) }.firstOrNull { it.isNotBlank() && !it.startsWith("data:") }
        ?: img.attr("srcset").substringBefore(' ').takeIf { it.isNotBlank() }
    return absUrl(base, raw)
}

private val chapterRegex = Regex("(?i)(chapter|chap\\.?|bab|volume|vol\\.?|ch\\.?)\\s*\\.?\\s*\\d|prolog|epilog|prologue|epilogue")

/** Fetcher cadangan: WebView asli menjalankan JS sehingga challenge Cloudflare ("Just a moment...") bisa lewat. */
private object WebFetcher {
    private fun unquote(raw: String?): String =
        if (raw == null || raw == "null") "" else runCatching { JSONTokener(raw).nextValue().toString() }.getOrDefault(raw)

    private suspend fun js(wv: WebView, code: String): String = suspendCancellableCoroutine { c ->
        wv.evaluateJavascript(code) { c.resume(unquote(it)) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun html(ctx: Context, url: String, readyJs: String?): String = withContext(Dispatchers.Main) {
        val wv = WebView(ctx)
        try {
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.userAgentString = NOVEL_UA
            wv.settings.blockNetworkImage = true
            wv.webViewClient = WebViewClient()
            wv.loadUrl(url)
            delay(1500)
            val start = System.currentTimeMillis()
            var unblockedAt = 0L
            while (System.currentTimeMillis() - start < 32_000) {
                val title = js(wv, "document.title")
                val blocked = title.contains("just a moment", true) || title.contains("attention required", true) || title.contains("sebentar", true)
                if (!blocked) {
                    if (unblockedAt == 0L) unblockedAt = System.currentTimeMillis()
                    val complete = js(wv, "document.readyState") == "complete"
                    val ready = readyJs == null || js(wv, readyJs) == "true"
                    if (complete && ready) break
                    if (System.currentTimeMillis() - unblockedAt > 9_000) break
                }
                delay(700)
            }
            js(wv, "document.documentElement.outerHTML")
        } finally {
            runCatching { wv.stopLoading(); wv.destroy() }
        }
    }
}

object NovelScraper {
    private var appCtx: Context? = null
    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    private fun looksBlocked(body: String) =
        body.contains("<title>Just a moment", true) || (body.contains("cf-chl", true) && body.length < 40_000) || body.contains("Attention Required! | Cloudflare", true)

    private fun httpGet(url: String): Pair<Int, String> {
        val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        val b = Request.Builder().url(url).header("User-Agent", NOVEL_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "id-ID,id;q=0.9,en;q=0.7")
        if (!cookie.isNullOrBlank()) b.header("Cookie", cookie)
        novelHttp.newCall(b.build()).execute().use { r -> return r.code to r.body?.string().orEmpty() }
    }

    /** OkHttp dulu (cepat); kalau diblokir Cloudflare / butuh JS, jatuh ke WebView. */
    private suspend fun document(url: String, forceWeb: Boolean = false, readyJs: String? = null): Document = withContext(Dispatchers.IO) {
        if (!forceWeb) {
            val first = runCatching { httpGet(url) }.getOrNull()
            if (first != null) {
                if (first.first in 200..299 && !looksBlocked(first.second)) return@withContext Jsoup.parse(first.second, url)
                if (first.first == 404) error("Halaman tidak ditemukan (404)")
            }
        }
        val ctx = appCtx ?: error("Scraper belum diinisialisasi")
        val html = WebFetcher.html(ctx, url, readyJs)
        if (html.length < 400 || looksBlocked(html)) error("Situs memblokir akses (Cloudflare). Coba sumber lain atau ulangi sebentar lagi.")
        Jsoup.parse(html, url)
    }

    // ---------- Katalog ----------

    private fun catalogCandidates(source: NovelSource, page: Int, genre: String? = null): List<String> = when {
        // Sakura: beranda (/) = daftar update terbaru lengkap dengan cover; /daftar-novel/ cuma judul A-Z tanpa cover (cadangan)
        source == NovelSource.SAKURA && genre != null -> if (page <= 1) listOf("/genre/$genre/") else listOf("/genre/$genre/page/$page/")
        source == NovelSource.SAKURA -> if (page <= 1) listOf("/", "/daftar-novel/") else listOf("/page/$page/")
        page <= 1 -> listOf("/novel-tag/novel-jepang/", "/novel/")
        else -> listOf("/novel-tag/novel-jepang/page/$page/", "/novel/page/$page/")
    }

    suspend fun latest(source: NovelSource, page: Int = 1, genre: String? = null): List<NovelItem> {
        var lastError: Exception? = null
        for (path in catalogCandidates(source, page, genre)) {
            try {
                val items = parseCatalog(source, document(source.base + path))
                if (items.isNotEmpty()) return items
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { lastError = e }
        }
        if (lastError != null) throw lastError
        return emptyList()
    }

    suspend fun search(source: NovelSource, query: String, page: Int = 1): List<NovelItem> {
        if (query.isBlank()) return latest(source, page)
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val url = when (source) {
            NovelSource.SAKURA -> if (page <= 1) "${source.base}/?s=$q" else "${source.base}/page/$page/?s=$q"
            NovelSource.MEIO -> if (page <= 1) "${source.base}/?s=$q&post_type=wp-manga" else "${source.base}/page/$page/?s=$q&post_type=wp-manga"
        }
        return parseCatalog(source, document(url))
    }

    /** Parser berbasis pola URL (/series/slug/ atau /novel/slug/) — tidak tergantung nama class tema. */
    private fun parseCatalog(source: NovelSource, doc: Document): List<NovelItem> {
        val key = source.itemPath.trim('/')
        fun slugPath(href: String): Boolean {
            val seg = runCatching { URL(href).path.trim('/').split('/') }.getOrNull() ?: return false
            return seg.size == 2 && seg[0] == key && seg[1].isNotBlank()
        }
        // Beranda Sakura memuat blok "Random Novel" di atas daftar update; ambil blok update saja
        val scope = doc.select(".flexbox3-item a[href]").ifEmpty { doc.select("a[href]") }
        val anchors = scope.mapNotNull { a -> absUrl(source.base, a.attr("href"))?.takeIf { slugPath(it) }?.let { it to a } }
        val byUrl = linkedMapOf<String, MutableList<Element>>()
        anchors.forEach { (u, a) -> byUrl.getOrPut(u.substringBefore('#').substringBefore('?')) { mutableListOf() }.add(a) }
        val result = byUrl.mapNotNull { (href, list) ->
            val title = list.flatMap { a -> listOf(a.selectFirst("img")?.attr("alt").orEmpty(), a.attr("title"), a.selectFirst("h1,h2,h3,h4,.tt,.post-title")?.text().orEmpty(), a.text()) }
                .map { it.trim() }.firstOrNull { it.length > 2 && !chapterRegex.containsMatchIn(it) && !it.equals("read more", true) && !it.equals("baca", true) }
                ?: return@mapNotNull null
            var cover: String? = null
            for (a in list) {
                cover = a.imgUrl(source.base)
                if (cover != null) break
                var el: Element? = a.parent(); var depth = 0
                while (el != null && depth < 3 && cover == null) {
                    val distinct = el.select("a[href]").mapNotNull { x -> absUrl(source.base, x.attr("href"))?.takeIf { slugPath(it) }?.substringBefore('#')?.substringBefore('?') }.toSet()
                    if (distinct.size > 1) break
                    cover = el.imgUrl(source.base)
                    el = el.parent(); depth++
                }
                if (cover != null) break
            }
            NovelItem(href, title, href, cover, source = source.name.lowercase())
        }
        if (result.isNotEmpty()) return result.take(60)
        // Cadangan: kartu apa pun yang punya gambar + link internal
        val host = URL(source.base).host
        return doc.select("a[href]:has(img)").mapNotNull { a ->
            val href = absUrl(source.base, a.attr("href"))?.substringBefore('#') ?: return@mapNotNull null
            val path = runCatching { URL(href).path.lowercase() }.getOrNull() ?: return@mapNotNull null
            if (runCatching { URL(href).host }.getOrNull() != host || path.length < 3) return@mapNotNull null
            if (listOf("/page/", "/genre", "/tag", "/category", "/author", "/wp-", "/feed").any { path.contains(it) } || chapterRegex.containsMatchIn(path.replace('-', ' '))) return@mapNotNull null
            val title = listOf(a.selectFirst("img")?.attr("alt").orEmpty(), a.attr("title"), a.text()).map { it.trim() }.firstOrNull { it.length > 2 } ?: return@mapNotNull null
            NovelItem(href, title, href, a.imgUrl(source.base), source = source.name.lowercase())
        }.distinctBy { it.url }.take(60)
    }

    // ---------- Detail + daftar chapter ----------

    private fun parseMadaraChapters(doc: Document, base: String): List<NovelChapter> =
        doc.select("li.wp-manga-chapter").mapNotNull { li ->
            val a = li.selectFirst("a[href]") ?: return@mapNotNull null
            val href = absUrl(base, a.attr("href")) ?: return@mapNotNull null
            if (href.endsWith("#")) return@mapNotNull null
            val date = li.selectFirst(".chapter-release-date")?.text()?.trim().orEmpty()
            val raw = a.clone().also { it.select(".chapter-release-date, i, img").remove() }.text().trim()
            val locked = li.hasClass("premium") || li.hasClass("locked") || Regex("(?i)\\[\\s*\\d+\\s*koin\\s*\\]|koin").containsMatchIn(raw) && !raw.contains("gratis", true)
            val label = raw.replace(Regex("(?i)\\[\\s*(gratis|\\d+\\s*koin)\\s*\\]"), "").replace(Regex("\\s+"), " ").trim()
            if (label.isBlank()) null else NovelChapter(label, href, date, locked)
        }

    /** Halaman seri Sakura: <ul class="series-chapterlists"><li><a title=...><span>judul</span><span class="date">dd/mm/yyyy</span></a></li> */
    private fun parseSakuraChapters(doc: Document): List<NovelChapter> =
        doc.select(".series-chapterlists li a[href]").mapNotNull { a ->
            val href = absUrl(NovelSource.SAKURA.base, a.attr("href"))?.substringBefore('#') ?: return@mapNotNull null
            val date = a.selectFirst(".date")?.text()?.trim().orEmpty()
            val raw = (a.selectFirst("span:not(.date)")?.text() ?: a.attr("title")).replace(Regex("\\s+"), " ").trim()
            val label = raw.replace(Regex("(?i)\\s*bahasa indonesia\\s*$"), "").trim()
            if (label.isBlank()) null else NovelChapter(label, href, date)
        }.distinctBy { it.url }

    private val watermark = Regex("(?i)^[\\s—–-]*sakuranovel\\.id[\\s—–-]*$")

    /**
     * Sakura menyimpan isi chapter sebagai Base64 (UTF-8) di atribut #chapter-content[data-content],
     * lalu JS halaman yang mendekodenya. Jadi cukup decode sendiri — tidak perlu WebView.
     */
    private fun decodeEncoded(doc: Document): List<String>? {
        val enc = doc.selectFirst("#chapter-content[data-content]")?.attr("data-content")?.takeIf { it.length > 40 } ?: return null
        val html = runCatching { String(Base64.decode(enc, Base64.DEFAULT), Charsets.UTF_8) }.getOrNull() ?: return null
        val root = Jsoup.parseBodyFragment(html).body()
        root.select("script,style,iframe,.code-block,.adsbygoogle").remove()
        val out = mutableListOf<String>()
        for (p in root.select("p, h2, h3, h4")) {
            val t = p.text().replace('\u00A0', ' ').trim()
            if (t.isNotBlank()) {
                if (!watermark.matches(t)) out.add(t)
            } else {
                p.select("img").forEach { img ->
                    val u = img.attr("src").ifBlank { img.attr("data-src") }
                    if (u.startsWith("http")) out.add(NOVEL_IMG + u)
                }
            }
        }
        return out.takeIf { l -> l.any { !it.startsWith(NOVEL_IMG) } }
    }

    private fun parseGenericChapters(doc: Document, source: NovelSource): List<NovelChapter> {
        val host = URL(source.base).host
        val seriesKey = source.itemPath
        return doc.select("a[href]").mapNotNull { a ->
            val href = absUrl(source.base, a.attr("href"))?.substringBefore('#') ?: return@mapNotNull null
            val u = runCatching { URL(href) }.getOrNull() ?: return@mapNotNull null
            if (u.host != host || u.path.startsWith(seriesKey) || u.path.length < 4) return@mapNotNull null
            if (listOf("/genre", "/tag", "/category", "/author", "/page/", "/wp-").any { u.path.contains(it) }) return@mapNotNull null
            val label = a.text().replace(Regex("\\s+"), " ").trim().ifBlank { a.attr("title").trim() }
            if (label.isBlank() || !chapterRegex.containsMatchIn(label)) return@mapNotNull null
            val date = Regex("\\d{1,2}/\\d{1,2}/\\d{4}").find(label)?.value.orEmpty()
            NovelChapter(label.replace(Regex("(?i)\\s*bahasa indonesia\\s*"), " ").replace(Regex("\\s*\\d{1,2}/\\d{1,2}/\\d{4}\\s*$"), "").trim(), href, date)
        }.distinctBy { it.url }
    }

    private fun chapterNumber(t: String): Double? = Regex("(\\d+(?:\\.\\d+)?)").findAll(t).lastOrNull()?.value?.toDoubleOrNull()

    /** Situs biasanya menaruh chapter terbaru di atas; reader butuh urutan naik (1..N). */
    private fun ascending(list: List<NovelChapter>, source: NovelSource): List<NovelChapter> {
        if (list.size < 2) return list
        // Sakura selalu terbaru-di-atas; penomoran "Volume X Chapter Y" bikin deteksi angka tidak andal, jadi balik langsung
        if (source == NovelSource.SAKURA) return list.reversed()
        val a = chapterNumber(list.first().title); val b = chapterNumber(list.last().title)
        return if (a != null && b != null && a > b) list.reversed() else list
    }

    private suspend fun madaraAjaxChapters(novelUrl: String): List<NovelChapter> = withContext(Dispatchers.IO) {
        val u = novelUrl.trimEnd('/') + "/ajax/chapters/"
        val cookie = runCatching { CookieManager.getInstance().getCookie(u) }.getOrNull()
        val b = Request.Builder().url(u).post("".toRequestBody()).header("User-Agent", NOVEL_UA)
            .header("X-Requested-With", "XMLHttpRequest").header("Referer", novelUrl)
        if (!cookie.isNullOrBlank()) b.header("Cookie", cookie)
        runCatching {
            novelHttp.newCall(b.build()).execute().use { r ->
                if (!r.isSuccessful) emptyList() else parseMadaraChapters(Jsoup.parse(r.body?.string().orEmpty(), novelUrl), URL(novelUrl).let { "${it.protocol}://${it.host}" })
            }
        }.getOrDefault(emptyList())
    }

    suspend fun detail(source: NovelSource, novel: NovelItem): Pair<NovelItem, List<NovelChapter>> {
        var doc = document(novel.url)
        fun meta(p: String) = doc.selectFirst("meta[property=$p]")?.attr("content")?.trim().orEmpty()
        val title = doc.selectFirst(".series-titlex h2, h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: meta("og:title").substringBefore(" - ").replace(Regex("(?i)^baca novel\\s+"), "").ifBlank { novel.title }
        val synopsis = doc.selectFirst(".series-synops, .summary__content, .description-summary, .entry-content[itemprop=description], .synp .entry-content, .sinopsis, .desc, .synopsis, [itemprop=description]")
            ?.select("p")?.joinToString("\n\n") { it.text().trim() }?.takeIf { it.isNotBlank() }
            ?: meta("og:description").ifBlank { novel.synopsis }
        val author = doc.select(".series-infolist li").firstOrNull { it.selectFirst("b")?.text()?.contains("author", true) == true }?.selectFirst("span")?.text()?.trim()
            ?: doc.selectFirst(".author-content a, .author a, .fmed b, .author")?.text()?.trim().orEmpty()
        val sakuraGenres = doc.select(".series-genres a").map { it.text().trim() }.filter { it.isNotBlank() }.distinct()
        val genres = sakuraGenres.ifEmpty { doc.select(".genres-content a, .mgen a, .genre a, .genres a, a[href*=/genre/], a[rel=tag]").map { it.text().trim() }.filter { it.isNotBlank() && it.length < 28 }.distinct().take(12) }
        val cover = meta("og:image").takeIf { it.isNotBlank() } ?: doc.selectFirst(".summary_image, .thumb, .seriestu-cover, .info-image")?.imgUrl(source.base)
        val updated = novel.copy(title = title.ifBlank { novel.title }, synopsis = synopsis, author = author, genres = genres, cover = absUrl(source.base, cover) ?: novel.cover)

        var chapters = parseMadaraChapters(doc, source.base)
        if (chapters.isEmpty() && source == NovelSource.SAKURA) chapters = parseSakuraChapters(doc)
        if (chapters.isEmpty() && source == NovelSource.MEIO) chapters = madaraAjaxChapters(novel.url)
        if (chapters.isEmpty()) chapters = parseGenericChapters(doc, source)
        if (chapters.isEmpty()) {
            // Daftar chapter dimuat lewat JS -> render halaman dengan WebView lalu parse ulang
            doc = document(novel.url, forceWeb = true, readyJs = "document.querySelectorAll('li.wp-manga-chapter, a[href*=chapter]').length > 3")
            chapters = parseMadaraChapters(doc, source.base).ifEmpty { parseGenericChapters(doc, source) }
        }
        return updated to ascending(chapters, source).take(4000)
    }

    // ---------- Baca chapter ----------

    private fun extractParagraphs(doc: Document): List<String> {
        decodeEncoded(doc)?.let { return it }
        val candidates = listOf(".reading-content .text-left", ".reading-content", "#chapter-content", ".chapter-content", ".text-left", ".entry-content", ".post-content", ".reading", "article")
        var root: Element? = candidates.firstNotNullOfOrNull { s -> doc.selectFirst(s)?.takeIf { it.select("p").size >= 3 } }
        if (root == null) root = doc.select("div, article, section").maxByOrNull { e -> e.children().count { it.tagName() == "p" } }?.takeIf { it.children().count { c -> c.tagName() == "p" } >= 3 }
        root = root ?: candidates.firstNotNullOfOrNull { doc.selectFirst(it) } ?: return emptyList()
        root.select("script,style,iframe,form,nav,header,footer,.ads,.advertisement,.adsbygoogle,.sharedaddy,.social-share,.navigation,.code-block,.wp-block-buttons,.chapter-nav,.nav-links,.comments-area,#comments").remove()
        val ps = root.select("p, blockquote, h2, h3, h4").map { it.text().trim() }.filter { it.length > 1 }
        val lines = if (ps.size >= 2) ps else root.wholeText().split(Regex("\\n+")).map { it.trim() }.filter { it.length > 1 }
        val junk = Regex("(?i)^(baca (selengkapnya|novel)|bergabung|join (discord|grup)|dukung kami|donasi|prev(ious)?|next|sebelumnya|selanjutnya|daftar chapter)\\b")
        return lines.filterNot { junk.containsMatchIn(it) }.take(2500)
    }

    suspend fun read(source: NovelSource, chapter: NovelChapter): NovelText {
        var doc = document(chapter.url)
        var paras = extractParagraphs(doc)
        if (paras.size < 2) {
            doc = document(chapter.url, forceWeb = true, readyJs = "document.querySelectorAll('p').length > 3")
            paras = extractParagraphs(doc)
        }
        if (paras.isEmpty()) {
            val body = doc.text()
            if (chapter.locked || body.contains("koin", true) || body.contains("login", true)) error("Chapter ini terkunci (butuh koin/login di ${source.label}). Pilih chapter bertanda [Gratis] atau ganti sumber.")
            error("Isi chapter tidak terbaca dari halaman ini.")
        }
        val title = doc.selectFirst("h1, .title-chapter, #chapter-heading, .chapter-title, .entry-title")?.text()?.replace(Regex("\\s+"), " ")?.replace(Regex("(?i)\\s*bahasa indonesia\\s*$"), "")?.trim().orEmpty().ifBlank { chapter.title }
        val prev = doc.selectFirst(".entry-paginations .pagi-prev a[href]")?.attr("href")?.let { absUrl(chapter.url, it) }
        val next = doc.selectFirst(".entry-paginations .pagi-next a[href]")?.attr("href")?.let { absUrl(chapter.url, it) }
        return NovelText(title, paras, prev, next)
    }
}

class NovelStore private constructor(ctx: Context) {
    companion object {
        @Volatile private var instance: NovelStore? = null
        fun get(ctx: Context): NovelStore = instance ?: synchronized(this) { instance ?: NovelStore(ctx.applicationContext).also { instance = it } }
    }
    private val prefs = ctx.getSharedPreferences("lexiaa_novel", Context.MODE_PRIVATE)
    // progres baca (index chapter terakhir per novel) disimpan terpisah dari data yang disinkron ke akun
    private val progressPrefs = ctx.getSharedPreferences("lexiaa_novel_progress", Context.MODE_PRIVATE)
    fun progress(n: NovelItem): Int = progressPrefs.getInt(n.url, -1)
    fun setProgress(n: NovelItem, index: Int) { progressPrefs.edit().putInt(n.url, index).apply() }
    val saved = mutableStateListOf<NovelItem>()
    val history = mutableStateListOf<NovelItem>()
    init { load("saved", saved); load("history", history) }
    /** Muat ulang dari penyimpanan (dipanggil Account setelah data dari cloud masuk) */
    fun reload() { saved.clear(); history.clear(); load("saved", saved); load("history", history) }
    private fun json(n: NovelItem) = JSONObject().put("id", n.id).put("title", n.title).put("url", n.url).put("cover", n.cover ?: "").put("synopsis", n.synopsis).put("author", n.author).put("source", n.source).put("genres", JSONArray(n.genres))
    private fun from(o: JSONObject) = NovelItem(o.optString("id"), o.optString("title"), o.optString("url"), o.optString("cover").ifBlank { null }, o.optString("synopsis"), o.optString("author"), o.optJSONArray("genres")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList(), o.optString("source", "sakura"))
    private fun load(key: String, into: MutableList<NovelItem>) { runCatching { val a = JSONArray(prefs.getString(key, "[]")); for (i in 0 until a.length()) into.add(from(a.getJSONObject(i))) } }
    private fun save(key: String, list: List<NovelItem>) { val a = JSONArray(); list.forEach { a.put(json(it)) }; prefs.edit().putString(key, a.toString()).apply() }
    fun isSaved(n: NovelItem) = saved.any { it.id == n.id }
    fun toggle(n: NovelItem) { val i = saved.indexOfFirst { it.id == n.id }; if (i >= 0) saved.removeAt(i) else saved.add(0, n); save("saved", saved) }
    fun opened(n: NovelItem) { history.removeAll { it.id == n.id }; history.add(0, n); while (history.size > 60) history.removeAt(history.lastIndex); save("history", history) }
}
