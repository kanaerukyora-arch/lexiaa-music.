package com.lexiaa.music

import kotlinx.coroutines.CancellationException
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

    /** Jarak edit (Damerau-Levenshtein sederhana: salah ketik & huruf kebalik dihitung 1) */
    private fun lev(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var p2 = IntArray(b.length + 1)
        var p1 = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val c = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(p1[j] + 1, cur[j - 1] + 1, p1[j - 1] + c)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, p2[j - 2] + 1)
                cur[j] = v
            }
            val t = p2; p2 = p1; p1 = cur; cur = t
        }
        return p1[b.length]
    }

    /** Kemiripan ketat dua judul utuh, 0..1 (dipakai buat nyocokin judul antar sumber) */
    fun ratio(a: String, b: String): Double {
        val x = norm(a).replace(" ", "")
        val y = norm(b).replace(" ", "")
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        return 1.0 - lev(x, y).toDouble() / maxOf(x.length, y.length)
    }

    private fun tokSim(x: String, y: String): Double {
        if (x == y) return 1.0
        if (x.length >= 3 && y.startsWith(x)) return 0.92
        if (x.length < 3 || y.length < 3) return 0.0
        val d = lev(x, y)
        val m = maxOf(x.length, y.length)
        return if (d <= maxOf(1, m / 3)) 1.0 - d.toDouble() / m else 0.0
    }

    /** Kemiripan longgar buat pencarian: toleran salah ketik, kata kurang/lebih, dan potongan judul */
    fun fuzzy(query: String, title: String): Double {
        val a = norm(query)
        val b = norm(title)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val sa = a.replace(" ", "")
        val sb = b.replace(" ", "")
        if (sa == sb) return 1.0
        if (sa.length >= 3 && sb.contains(sa)) return 0.9 + 0.1 * sa.length / sb.length
        val whole = 1.0 - lev(sa, sb).toDouble() / maxOf(sa.length, sb.length)
        val qt = a.split(' ')
        val tt = b.split(' ')
        var sum = 0.0
        for (x in qt) {
            var best = 0.0
            for (y in tt) { val sc = tokSim(x, y); if (sc > best) best = sc }
            sum += best
        }
        val tok = sum / qt.size - 0.02 * minOf(5, maxOf(0, tt.size - qt.size))
        return maxOf(whole, tok * 0.95)
    }

    fun fuzzyAny(queries: Collection<String>, titles: Collection<String>): Double {
        var best = 0.0
        for (q in queries) for (t in titles) { val sc = fuzzy(q, t); if (sc > best) best = sc }
        return best
    }

    private fun isLatin(s: String) = s.isNotEmpty() && s.count { it.code < 128 } >= s.length * 0.8

    /** Nama genre (Indonesia/Inggris) -> slug genre Komiku */
    fun genreSlug(name: String): String = when (val n = name.trim().lowercase()) {
        "aksi" -> "action"
        "fantasi" -> "fantasy"
        "romantis" -> "romance"
        "komedi" -> "comedy"
        "horor" -> "horror"
        "misteri" -> "mystery"
        "fiksi sains", "sci-fi" -> "sci-fi"
        "supranatural" -> "supernatural"
        "petualangan" -> "adventure"
        else -> n.replace(Regex("[^a-z0-9]+"), "-").trim('-')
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
                origLang = langOf(type), sourceId = SRC,
                alts = listOfNotNull(b.selectFirst("span.judul2")?.text()?.trim()?.takeIf { it.isNotBlank() })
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
        "random" -> "rand"
        else -> "meta_value_num"   // populer / rating
    }

    private fun tipe(langs: List<String>) = when {
        langs.contains("ja") -> "manga"
        langs.contains("ko") -> "manhwa"
        langs.any { it.startsWith("zh") } -> "manhua"
        else -> ""
    }

    /** Pencarian mentah ke situs Komiku (nggak toleran salah ketik) */
    suspend fun search(q: String): List<Manga> {
        val h = html("api", "/?post_type=manga&s=" + URLEncoder.encode(q.trim(), "UTF-8"))
        return parseList(parse(h)).map { it.manga }
    }

    /**
     * Pencarian pintar: tetap ketemu walau salah ketik, dan bisa pakai judul lain
     * (judul alternatif Komiku + semua judul/alias dari MangaDex).
     */
    suspend fun fuzzySearch(query: String, limit: Int = 30): List<Manga> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val tokens = norm(q).split(' ').filter { it.length >= 3 }.sortedByDescending { it.length }

        // gelombang 1: kata kunci mentah + potongan kata (buat menjaring salah ketik) + alias MangaDex
        val terms = LinkedHashSet<String>()
        terms.add(q)
        tokens.take(2).forEach { terms.add(it) }
        tokens.take(2).filter { it.length >= 5 }.forEach { terms.add(it.take(4)) }

        val failed = java.util.concurrent.atomic.AtomicInteger(0)
        val tried = java.util.concurrent.atomic.AtomicInteger(0)
        suspend fun fetchAll(list: Collection<String>): List<Manga> = coroutineScope {
            list.map { t ->
                async {
                    tried.incrementAndGet()
                    try { search(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { failed.incrementAndGet(); emptyList() }
                }
            }.awaitAll().flatten()
        }

        val (first, aliasJob) = coroutineScope {
            val al = async {
                try { MangaDex.aliases(q) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList<List<String>>() }
            }
            val f = fetchAll(terms.take(5))
            f to al.await()
        }

        // semua judul yang dianggap "yang dimaksud user": ketikan + alias dari hasil MangaDex yang mirip
        val names = LinkedHashSet<String>()
        names.add(q)
        for (titles in aliasJob) {
            val lat = titles.filter { isLatin(it) }
            if (lat.isNotEmpty() && lat.maxOf { fuzzy(q, it) } >= 0.6) lat.take(8).forEach { names.add(it) }
        }

        // gelombang 2: cari ulang pakai alias yang belum dicoba
        val extraTerms = names.filter { it !in terms }.take(3)
        val second = if (extraTerms.isNotEmpty()) fetchAll(extraTerms) else emptyList()

        if (tried.get() > 0 && failed.get() == tried.get()) throw IOException("Komiku tidak bisa dihubungi")

        val scored = (first + second).distinctBy { it.id }
            .map { m -> m to fuzzyAny(names, listOf(m.title) + m.alts) }
            .filter { it.second >= 0.55 }
            .sortedWith(compareByDescending<Pair<Manga, Double>> { it.second }.thenBy { it.first.title.length })
        return scored.take(limit).map { it.first }
    }

    /** Pustaka Komiku, halaman 1..n (genre = slug genre Komiku, opsional) */
    suspend fun browse(order: String, origLang: List<String>, genre: String?, page: Int): List<KItem> {
        val g = genre?.let { URLEncoder.encode(it, "UTF-8") }.orEmpty()
        val h = html("api", "/manga/page/$page/?orderby=${orderBy(order)}&genre=$g&tipe=${tipe(origLang)}")
        return parseList(parse(h))
    }

    suspend fun latest(origLang: List<String>, want: Int): List<LatestItem> =
        browse("latestUploadedChapter", origLang, null, 1)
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
        val titles = (listOf(m.title) + m.alts).filter { it.isNotBlank() }.distinct().take(5)
        if (titles.none { norm(it).isNotEmpty() }) return null
        var ok = false
        var bestScore = 0.0
        var bestSlug: String? = null
        val results = coroutineScope {
            titles.take(3).map { t ->
                async { try { search(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { null } }
            }.awaitAll()
        }
        for (res in results) {
            if (res == null) continue
            ok = true
            for (k in res) {
                var sc = 0.0
                for (a in titles) for (b in listOf(k.title) + k.alts) { val r = ratio(a, b); if (r > sc) sc = r }
                if (sc > bestScore) { bestScore = sc; bestSlug = k.id.removePrefix(PREFIX) }
            }
        }
        val slug = if (bestScore >= 0.8) bestSlug else null
        if (ok) matchCache[m.id] = slug ?: ""
        return slug
    }
}

// =====================================================================================
//  MANGAHUB: satu pintu buat UI. Otomatis milih sumber, tanpa pemilih sumber.
//   - Bahasa Indonesia: Komiku jadi sumber utama (beranda, jelajah, cari, bab);
//     MangaDex melengkapi judul yang nggak ada di Komiku, dan jadi cadangan kalau Komiku gagal.
//   - Bahasa lain: MangaDex; kalau kosong/tidak tersedia, jatuh ke Komiku.
// =====================================================================================

object MangaHub {
    private class LState(val dexTotal: Int, val dexFailed: Boolean) {
        var kPage = 1
        var kDone = false
        val seen = HashSet<String>()
    }

    private val states = ConcurrentHashMap<String, LState>()

    private fun key(q: MQuery, lang: String) =
        listOf(q.title.orEmpty(), q.tagId.orEmpty(), q.genre.orEmpty(), q.order, q.origLang.joinToString(","), q.createdSince.orEmpty(), lang).joinToString("|")

    /** Komiku jadi sumber utama kalau bahasa bacaan = Indonesia (Komiku hanya berbahasa Indonesia) */
    private fun komikuFirst(q: MQuery, lang: String) = Komiku.enabled && q.tagId == null && (lang == "id" || q.genre != null)

    suspend fun list(q: MQuery, lang: String, offset: Int = 0, limit: Int = 20): MPage =
        if (Doujin.isKind(q.origLang)) Doujin.list(q, offset)
        else if (Webtoon.isKind(q.origLang)) Webtoon.list(q, offset)
        else if (komikuFirst(q, lang)) listKomiku(q, lang, offset, limit) else listDex(q, lang, offset, limit)

    // ---------------------------------------------------------------- Komiku dulu, MangaDex pelengkap

    private suspend fun listKomiku(q: MQuery, lang: String, offset: Int, limit: Int): MPage {
        val k = key(q, lang)
        if (offset == 0) states.remove(k)
        if (states.size > 80) states.clear()
        val st = states.getOrPut(k) { LState(0, false) }
        val items = ArrayList<Manga>()
        var err: Exception? = null

        if (!q.title.isNullOrBlank()) {
            // ---- cari: satu halaman hasil pintar (toleran salah ketik + semua judul)
            if (offset > 0) return MPage(emptyList(), offset)
            try {
                items.addAll(Komiku.fuzzySearch(q.title))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e
            }
            st.kDone = true
            // judul yang cuma ada di MangaDex (bab Indonesia) tetap ditampilkan, tanpa dobel
            val extra = try {
                MangaDex.list(q, lang, 0, 20).items
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            for (d in extra) {
                val names = listOf(d.title) + d.alts
                val dup = items.any { it.id == d.id || Komiku.fuzzyAny(names, listOf(it.title) + it.alts).let { sc -> sc >= 0.92 } }
                if (!dup && Komiku.fuzzyAny(listOf(q.title), names) >= 0.6) items.add(d)
            }
            if (items.isEmpty() && err != null) throw err
            return MPage(items, items.size)
        }

        // ---- jelajah / beranda: halaman demi halaman dari Komiku
        var tries = 0
        while (items.isEmpty() && !st.kDone && tries < 3) {
            tries++
            val raw = try {
                Komiku.browse(q.order, q.origLang, q.genre, st.kPage).map { it.manga }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e
                st.kDone = true
                emptyList()
            }
            st.kPage++
            if (raw.isEmpty()) st.kDone = true
            items.addAll(raw.filter { st.seen.add(Komiku.norm(it.title)) })
        }
        if (items.isEmpty() && offset == 0) {
            // Komiku gagal/kosong -> MangaDex sebagai cadangan
            val p = try { MangaDex.list(q, lang, 0, limit) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (err == null) err = e; null }
            if (p != null && p.items.isNotEmpty()) return p
            if (err != null) throw err
        }
        return MPage(items, offset + items.size + (if (st.kDone) 0 else 1))
    }

    // ---------------------------------------------------------------- MangaDex dulu (bahasa selain Indonesia), Komiku cadangan

    private suspend fun listDex(q: MQuery, lang: String, offset: Int, limit: Int): MPage {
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

        val komikuOk = Komiku.enabled && q.tagId == null && s.dexTotal == 0 && !s.dexFailed
        val dexDone = offset + items.size >= s.dexTotal
        if (komikuOk && dexDone && !s.kDone) {
            var tries = 0
            while (tries < 3 && !s.kDone) {
                tries++
                val raw = try {
                    if (!q.title.isNullOrBlank()) Komiku.fuzzySearch(q.title).also { s.kDone = true }
                    else Komiku.browse(q.order, q.origLang, q.genre, s.kPage).map { it.manga }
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

    // ---------------------------------------------------------------- update terbaru

    suspend fun latest(lang: String, origLang: List<String>, want: Int = 8): List<LatestItem> {
        if (Doujin.isKind(origLang)) return Doujin.latest(want)
        if (Webtoon.isKind(origLang)) return emptyList() // API Webtoon belum punya daftar "update terbaru"
        if (Komiku.enabled && lang == "id") {
            val k = try {
                Komiku.latest(origLang, want)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (k.isNotEmpty()) return k
        }
        val dex = try {
            MangaDex.latest(lang, origLang, want)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val out = ArrayList<LatestItem>(dex ?: emptyList())
        if (Komiku.enabled && out.isEmpty() && dex != null) {
            val k = try {
                Komiku.latest(origLang, want)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            out.addAll(k)
        }
        if (out.isEmpty() && dex == null) throw IOException("Gagal memuat update")
        return out
    }

    suspend fun detail(m: Manga): Manga =
        if (m.sourceId == Doujin.SRC) Doujin.detail(m)
        else if (m.sourceId == Webtoon.SRC) Webtoon.detail(m)
        else if (m.sourceId == Komiku.SRC) Komiku.detail(m.id.removePrefix(Komiku.PREFIX)) else MangaDex.detail(m.id)

    suspend fun rating(m: Manga): Double? = if (m.sourceId == Doujin.SRC) Doujin.rating(m) else if (m.sourceId == Komiku.SRC || m.sourceId == Webtoon.SRC) null else MangaDex.rating(m.id)

    // ---------------------------------------------------------------- bab

    private suspend fun komikuChaptersFor(m: Manga, onPartial: (List<MChapter>) -> Unit): List<MChapter> {
        val l = try {
            Komiku.findFor(m)?.let { Komiku.chapters(it, m.id) } ?: emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        if (l.isNotEmpty()) onPartial(l)
        return l
    }

    suspend fun chapters(m: Manga, lang: String, onPartial: (List<MChapter>) -> Unit): List<MChapter> {
        if (m.sourceId == Doujin.SRC) return Doujin.chapters(m, onPartial)
        if (m.sourceId == Webtoon.SRC) return Webtoon.chapters(m, onPartial)
        if (m.sourceId == Komiku.SRC) {
            val l = Komiku.chapters(m.id.removePrefix(Komiku.PREFIX), m.id)
            onPartial(l)
            return l
        }
        // judul asal MangaDex (pustaka/riwayat lama): bahasa Indonesia -> coba Komiku dulu
        if (Komiku.enabled && lang == "id") {
            val l = komikuChaptersFor(m, onPartial)
            if (l.isNotEmpty()) return l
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
        if (Komiku.enabled && lang != "id") {
            val l = komikuChaptersFor(m, onPartial)
            if (l.isNotEmpty()) return l
        }
        if (err != null) throw err
        return emptyList()
    }

    suspend fun pages(c: MChapter, saver: Boolean): List<String> =
        if (c.source == Doujin.SRC) Doujin.pages(c)
        else if (c.source == Webtoon.SRC) Webtoon.pages(c)
        else if (c.source == Komiku.SRC) Komiku.pages(c.id.removePrefix(Komiku.PREFIX)) else MangaDex.pages(c.id, saver)
}
