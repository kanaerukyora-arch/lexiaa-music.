package com.lexiaa.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =====================================================================================
//  KOMIKU  (komiku.org / komiku.id) - sumber bahasa Indonesia, di-parse dari HTML.
//  Tidak ada API resmi. Kalau situsnya ganti struktur, cukup benerin file ini;
//  untuk mematikan total: set Komiku.enabled = false.
// =====================================================================================

object Komiku {
    const val SRC = "komiku"
    const val PREFIX = "kmk:"
    const val REFERER = "https://komiku.org/"
    const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    /** Saklar darurat: false = Komiku mati total, aplikasi balik jadi MangaDex saja */
    @Volatile var enabled = true

    private const val BASE = "https://komiku.org/"
    private val HOSTS = listOf("komiku.org", "komiku.id") // domain cadangan kalau yang utama mati

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val gate = Semaphore(3)
    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()
    private const val TTL = 5 * 60_000L

    /** Gambar milik Komiku butuh header Referer biar nggak ditolak CDN-nya */
    fun isKomikuImage(url: String): Boolean {
        val h = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        return h.endsWith("komiku.org") || h.endsWith("komiku.id")
    }

    /** sub = "" (situs utama) atau "api" (api.komiku.org: daftar & pencarian) */
    private suspend fun html(sub: String, path: String): String = withContext(Dispatchers.IO) {
        val key = "$sub|$path"
        val now = System.currentTimeMillis()
        cache[key]?.let { (t, b) -> if (now - t < TTL) return@withContext b }
        var last: Exception? = null
        for (h in HOSTS) {
            val host = if (sub.isEmpty()) h else "$sub.$h"
            try {
                val body = gate.withPermit {
                    val req = Request.Builder().url("https://$host$path")
                        .header("User-Agent", UA)
                        .header("Referer", REFERER)
                        .header("Accept-Language", "id-ID,id;q=0.9,en;q=0.5")
                        .build()
                    client.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) throw IOException("Komiku HTTP ${r.code}")
                        r.body?.string().orEmpty()
                    }
                }
                if (body.isBlank()) throw IOException("Komiku kosong")
                cache[key] = now to body
                return@withContext body
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("Komiku tidak bisa dihubungi")
    }

    private fun parse(h: String): Document = Jsoup.parse(h, BASE)

    // ---------------------------------------------------------------- util

    fun norm(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun sim(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b || a.replace(" ", "") == b.replace(" ", "")) return 1.0
        val x = a.split(' ').toSet()
        val y = b.split(' ').toSet()
        return x.intersect(y).size.toDouble() / x.union(y).size
    }

    private fun mangaSlug(href: String): String? {
        val i = href.indexOf("/manga/")
        if (i < 0) return null
        return href.substring(i + 7).substringBefore('?').substringBefore('#').trim('/').takeIf { it.isNotBlank() }
    }

    private fun pathSlug(href: String): String {
        val noProto = href.removePrefix("https://").removePrefix("http://")
        val path = if (noProto.startsWith("/")) noProto else noProto.substringAfter('/', "")
        return path.substringBefore('?').substringBefore('#').trim('/')
    }

    /** Ambil URL gambar terbaik dari <img> (lazy-load aware). null kalau cuma placeholder. */
    private fun imgUrl(img: Element?): String? {
        if (img == null) return null
        for (attr in listOf("data-src", "data-lazy-src", "data-original", "src")) {
            var u = img.attr(attr).trim()
            if (u.isBlank() || u.contains("lazy.jpg") || u.startsWith("data:")) continue
            if (u.startsWith("//")) u = "https:$u"
            if (!u.startsWith("http")) continue
            return u.substringBefore('?')
        }
        return null
    }

    private fun langOf(type: String): String = when {
        type.contains("manhwa") -> "ko"
        type.contains("manhua") -> "zh"
        type.contains("manga") -> "ja"
        else -> ""
    }

    private fun numOf(s: String): String? =
        Regex("(\\d+(?:[.,]\\d+)?)").find(s)?.value?.replace(',', '.')

    private fun iso(d: String): String {
        val m = Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})").find(d) ?: return ""
        val (dd, mm, yy) = m.destructured
        return String.format("%s-%02d-%02dT00:00:00+07:00", yy, mm.toInt(), dd.toInt())
    }

    // ---------------------------------------------------------------- daftar (pustaka, pencarian)

    class KItem(val manga: Manga, val chapter: MChapter?)

    private fun parseList(doc: Document): List<KItem> {
        val out = ArrayList<KItem>()
        for (b in doc.select("div.bge")) {
            val a = b.selectFirst("a[href*=/manga/]") ?: continue
            val slug = mangaSlug(a.attr("href")) ?: continue
            val title = (b.selectFirst("div.kan h3")?.text() ?: a.attr("title")).trim()
            if (title.isBlank()) continue
            val id = PREFIX + slug
            val type = b.selectFirst("div.tpe1_inf b")?.text()?.lowercase().orEmpty()
            val m = Manga(
                id = id, title = title, cover = imgUrl(b.selectFirst("img")),
                desc = b.selectFirst("div.kan p")?.text()?.trim().orEmpty().take(300),
                origLang = langOf(type), sourceId = SRC
            )
            // bab terbaru (kalau ada): link terakhir di blok .new1
            val last = b.select("div.new1 a").lastOrNull()
            val ch = last?.let { l ->
                val cs = pathSlug(l.attr("href"))
                val n = numOf(l.text()) ?: numOf(cs.substringAfterLast("chapter-").replace('-', '.'))
                if (cs.isBlank()) null else MChapter(
                    id = PREFIX + cs, num = n, vol = null, title = "", lang = "id",
                    group = "Komiku", pages = 0, publishAt = "", mangaId = id
                )
            }
            out.add(KItem(m, ch))
        }
        return out
    }

    private fun orderBy(o: String) = when (o) {
        "latestUploadedChapter" -> "modified"
        "createdAt" -> "date"
        else -> "meta_value_num"   // populer / rating
    }

    private fun tipe(langs: List<String>) = when {
        langs.contains("ja") -> "manga"
        langs.contains("ko") -> "manhwa"
        langs.any { it.startsWith("zh") } -> "manhua"
        else -> ""
    }

    suspend fun search(q: String): List<Manga> {
        val h = html("api", "/?post_type=manga&s=" + URLEncoder.encode(q.trim(), "UTF-8"))
        return parseList(parse(h)).map { it.manga }
    }

    /** Pustaka Komiku, halaman 1..n */
    suspend fun browse(order: String, origLang: List<String>, page: Int): List<KItem> {
        val h = html("api", "/manga/page/$page/?orderby=${orderBy(order)}&tipe=${tipe(origLang)}")
        return parseList(parse(h))
    }

    suspend fun latest(origLang: List<String>, want: Int): List<LatestItem> =
        browse("latestUploadedChapter", origLang, 1)
            .mapNotNull { k -> k.chapter?.let { LatestItem(k.manga, it) } }
            .take(want)

    // ---------------------------------------------------------------- detail & bab

    suspend fun detail(slug: String): Manga {
        val doc = parse(html("", "/manga/$slug/"))
        var title = ""; var author = ""; var status = ""; var kind = ""
        for (tr in doc.select("table.inftable tr")) {
            val td = tr.select("td")
            if (td.size < 2) continue
            val k = td[0].text().lowercase()
            val v = td[1].text().trim()
            when {
                k.contains("judul komik") -> title = v
                k.contains("pengarang") || k.contains("author") -> author = v
                k.startsWith("status") -> status = v
                k.contains("jenis") -> kind = v
            }
        }
        if (title.isBlank()) title = doc.selectFirst("#Judul h1")?.text()?.removePrefix("Komik ")?.trim().orEmpty()
        val st = status.lowercase()
        val tags = doc.select("ul.genre li a span").map { it.text().trim() }.filter { it.isNotBlank() }
            .ifEmpty { doc.select("ul.genre li a").map { it.text().trim() }.filter { it.isNotBlank() } }
        return Manga(
            id = PREFIX + slug,
            title = title.ifBlank { slug.replace('-', ' ') },
            cover = imgUrl(doc.selectFirst("section#Informasi div.ims img") ?: doc.selectFirst("div.ims img")),
            desc = (doc.selectFirst("p.desc")?.text() ?: "").trim(),
            author = author, tags = tags,
            status = when { st.contains("tamat") || st.contains("end") || st.contains("complete") -> "completed"; st.isNotBlank() -> "ongoing"; else -> "" },
            origLang = langOf(kind.lowercase()), sourceId = SRC
        )
    }

    /** Semua bab, urut dari terlama ke terbaru */
    suspend fun chapters(slug: String, mangaId: String): List<MChapter> {
        val doc = parse(html("", "/manga/$slug/"))
        val seen = HashSet<String>()
        val list = ArrayList<MChapter>()
        for (tr in doc.select("table#Daftar_Chapter tr")) {
            val a = tr.selectFirst("td.judulseries a") ?: continue
            val cs = pathSlug(a.attr("href"))
            if (cs.isBlank()) continue
            val label = (a.selectFirst("span")?.text() ?: a.text()).trim()
            val n = numOf(label)
            if (n != null && !seen.add(n)) continue
            list.add(
                MChapter(
                    id = PREFIX + cs, num = n, vol = null,
                    title = if (n == null) label else "",
                    lang = "id", group = "Komiku", pages = 0,
                    publishAt = iso(tr.selectFirst("td.tanggalseries")?.text().orEmpty()), mangaId = mangaId
                )
            )
        }
        return list.sortedBy { it.num?.toFloatOrNull() ?: -1f }
    }

    /** URL gambar halaman satu bab (slug bab, tanpa awalan kmk:) */
    suspend fun pages(chapterSlug: String): List<String> {
        val doc = parse(html("", "/$chapterSlug/"))
        return doc.select("#Baca_Komik img").mapNotNull { rawImg(it) }.distinct()
    }

    /** Untuk halaman bab: pertahankan URL apa adanya (query string jangan dibuang) */
    private fun rawImg(img: Element): String? {
        for (attr in listOf("data-src", "data-lazy-src", "src")) {
            var u = img.attr(attr).trim()
            if (u.isBlank() || u.contains("lazy.jpg") || u.startsWith("data:")) continue
            if (u.startsWith("//")) u = "https:$u"
            if (u.startsWith("http")) return u
        }
        return null
    }

    // ---------------------------------------------------------------- cari padanan judul MangaDex di Komiku

    private val matchCache = ConcurrentHashMap<String, String>() // id MangaDex -> slug Komiku ("" = tidak ada)

    suspend fun findFor(m: Manga): String? {
        matchCache[m.id]?.let { return it.takeIf { s -> s.isNotEmpty() } }
        val titles = (listOf(m.title) + m.alts).filter { it.isNotBlank() }.distinct().take(4)
        val want = titles.map { norm(it) }.filter { it.isNotEmpty() }
        if (want.isEmpty()) return null
        var bestScore = 0.0
        var bestSlug: String? = null
        var searched = false
        for (t in titles) {
            val res = try { search(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: continue
            searched = true
            for (k in res) {
                val kn = norm(k.title)
                val sc = want.maxOf { sim(it, kn) }
                if (sc > bestScore) { bestScore = sc; bestSlug = k.id.removePrefix(PREFIX) }
            }
            if (bestScore >= 1.0) break
        }
        val slug = if (bestScore >= 0.8) bestSlug else null
        if (searched) matchCache[m.id] = slug ?: ""
        return slug
    }
}

// =====================================================================================
//  MANGAHUB: satu pintu buat UI. Otomatis milih sumber, tanpa pemilih sumber.
//   - Bahasa Indonesia: hasil MangaDex dulu, lalu dilengkapi judul dari Komiku (tanpa dobel).
//   - Bahasa lain: MangaDex; kalau kosong/tidak tersedia, jatuh ke Komiku.
//   - Bab: MangaDex; kalau judul itu nggak punya bab, diambil dari Komiku.
// =====================================================================================

object MangaHub {
    private class LState(val dexTotal: Int, val dexFailed: Boolean) {
        var kPage = 1
        var kDone = false
        val seen = HashSet<String>()
    }

    private val states = ConcurrentHashMap<String, LState>()

    private fun key(q: MQuery, lang: String) =
        listOf(q.title.orEmpty(), q.tagId.orEmpty(), q.order, q.origLang.joinToString(","), q.createdSince.orEmpty(), lang).joinToString("|")

    suspend fun list(q: MQuery, lang: String, offset: Int = 0, limit: Int = 20): MPage {
        val k = key(q, lang)
        if (offset == 0) states.remove(k)
        if (states.size > 80) states.clear()

        val items = ArrayList<Manga>()
        var dexErr: Exception? = null
        val st = states[k]
        val known = st?.dexTotal ?: 0
        var dexTotal = known
        if (offset == 0 || offset < known) {
            try {
                val p = MangaDex.list(q, lang, offset, limit)
                items.addAll(p.items)
                if (offset == 0) dexTotal = p.total
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dexErr = e
            }
        }
        val s = st ?: LState(dexTotal, dexErr != null).also { states[k] = it }
        items.forEach { s.seen.add(Komiku.norm(it.title)) }

        val genre = q.tagId != null // genre MangaDex nggak ada padanannya di Komiku
        val komikuOk = Komiku.enabled && !genre && (lang == "id" || (s.dexTotal == 0 && !s.dexFailed))
        val dexDone = offset + items.size >= s.dexTotal
        if (komikuOk && dexDone && !s.kDone) {
            var tries = 0
            while (tries < 3 && !s.kDone) {
                tries++
                val raw = try {
                    if (!q.title.isNullOrBlank()) Komiku.search(q.title).also { s.kDone = true }
                    else Komiku.browse(q.order, q.origLang, s.kPage).map { it.manga }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    s.kDone = true
                    emptyList()
                }
                s.kPage++
                if (raw.isEmpty()) s.kDone = true
                val fresh = raw.filter { s.seen.add(Komiku.norm(it.title)) }
                items.addAll(fresh)
                if (fresh.isNotEmpty()) break
            }
        }
        if (items.isEmpty() && dexErr != null) throw dexErr
        val total = if (!dexDone) s.dexTotal else offset + items.size + (if (komikuOk && !s.kDone) 1 else 0)
        return MPage(items, total)
    }

    suspend fun latest(lang: String, origLang: List<String>, want: Int = 8): List<LatestItem> {
        val dex = try {
            MangaDex.latest(lang, origLang, want)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val out = ArrayList<LatestItem>(dex ?: emptyList())
        if (Komiku.enabled && out.size < want && (lang == "id" || dex?.isEmpty() == true)) {
            val seen = out.map { Komiku.norm(it.manga.title) }.toHashSet()
            val k = try {
                Komiku.latest(origLang, want * 2)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            for (li in k) if (out.size < want && seen.add(Komiku.norm(li.manga.title))) out.add(li)
        }
        if (out.isEmpty() && dex == null) throw IOException("Gagal memuat update")
        return out
    }

    suspend fun detail(m: Manga): Manga =
        if (m.sourceId == Komiku.SRC) Komiku.detail(m.id.removePrefix(Komiku.PREFIX)) else MangaDex.detail(m.id)

    suspend fun rating(m: Manga): Double? = if (m.sourceId == Komiku.SRC) null else MangaDex.rating(m.id)

    suspend fun chapters(m: Manga, lang: String, onPartial: (List<MChapter>) -> Unit): List<MChapter> {
        if (m.sourceId == Komiku.SRC) {
            val l = Komiku.chapters(m.id.removePrefix(Komiku.PREFIX), m.id)
            onPartial(l)
            return l
        }
        var err: Exception? = null
        val dex = try {
            MangaDex.chapters(m.id, lang, onPartial)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err = e
            emptyList()
        }
        if (dex.isNotEmpty()) return dex
        // MangaDex nggak punya bab buat judul ini -> cari di Komiku
        if (Komiku.enabled) {
            val l = try {
                Komiku.findFor(m)?.let { Komiku.chapters(it, m.id) } ?: emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (l.isNotEmpty()) { onPartial(l); return l }
        }
        if (err != null) throw err
        return emptyList()
    }

    suspend fun pages(c: MChapter, saver: Boolean): List<String> =
        if (c.source == Komiku.SRC) Komiku.pages(c.id.removePrefix(Komiku.PREFIX)) else MangaDex.pages(c.id, saver)
}
