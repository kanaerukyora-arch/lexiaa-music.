package com.lexiaa.music

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =====================================================================================
//  WEBTOON  (lewat API fazzcode: /api/webtoon/{home,search,detail,read,image})
//  Kunci API TIDAK ditulis di kode: diambil dari BuildConfig.WEBTOON_KEY, yang diisi dari
//  GitHub Secret "WEBTOON_KEY" saat build (sama seperti AUDD_TOKEN).
//
//  Bentuk JSON-nya belum dipastikan, jadi parsernya sengaja longgar (nyari field dengan
//  beberapa kemungkinan nama). Respons asli tiap endpoint dicetak ke Logcat dengan tag
//  "Webtoon" (300 karakter pertama) buat ngecek / ngencengin parser kalau ada yang meleset.
//  Saklar darurat: Webtoon.enabled = false.
// =====================================================================================

object Webtoon {
    const val SRC = "webtoon"
    const val PREFIX = "wt:"
    /** Penanda di MQuery.origLang / MKind.langs buat bilang "ini jenis Webtoon" */
    const val MARK = "webtoon"
    val LANGS: List<String> = listOf(MARK)
    const val REFERER = "https://www.webtoons.com/"
    private const val TAG = "Webtoon"
    private const val BASE = "https://v1.fazzcode.eu.cc/api/webtoon"

    @Volatile var enabled = true

    /** true = semua gambar lewat endpoint /image milik API (pakai kunci). false = langsung ke CDN pakai Referer. */
    @Volatile var proxyImages = false

    fun isKind(langs: List<String>) = langs.size == 1 && langs[0] == MARK

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val gate = Semaphore(3)
    private val cache = ConcurrentHashMap<String, Pair<Long, Any>>()
    private const val TTL = 5 * 60_000L

    // ---------------------------------------------------------------- gambar

    private fun host(url: String) = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")

    /** Gambar CDN Webtoon: butuh header Referer biar nggak ditolak */
    fun isCdnImage(url: String): Boolean {
        val h = host(url)
        return h.endsWith("pstatic.net") || h.endsWith("webtoons.com")
    }

    /** Gambar yang disajikan langsung oleh API-nya: butuh header Authorization */
    fun isApiImage(url: String) = host(url).endsWith("fazzcode.eu.cc")

    fun proxied(url: String): String =
        "$BASE/image".toHttpUrl().newBuilder().addQueryParameter("url", url).build().toString()

    // ---------------------------------------------------------------- HTTP

    private suspend fun get(path: String, vararg q: Pair<String, String>): Any = withContext(Dispatchers.IO) {
        if (!enabled) throw IOException("Webtoon dimatikan")
        val key = BuildConfig.WEBTOON_KEY
        if (key.isBlank()) throw IOException("Kunci API Webtoon belum dipasang (GitHub Secret WEBTOON_KEY)")

        val ck = path + "|" + q.joinToString("&") { it.first + "=" + it.second }
        val now = System.currentTimeMillis()
        cache[ck]?.let { (t, b) -> if (now - t < TTL) return@withContext b }

        val url = "$BASE/$path".toHttpUrl().newBuilder().apply { q.forEach { addQueryParameter(it.first, it.second) } }.build()
        val body = gate.withPermit {
            val req = Request.Builder().url(url)
                .header("Authorization", "Bearer $key")
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { r ->
                val s = r.body?.string().orEmpty()
                if (r.code == 401 || r.code == 403) throw IOException("Kunci API Webtoon ditolak (HTTP ${r.code})")
                if (!r.isSuccessful) throw IOException("Webtoon HTTP ${r.code}")
                s
            }
        }
        if (body.isBlank()) throw IOException("Webtoon kosong")
        Log.d(TAG, "$path -> ${body.take(300)}")

        val snippet = body.trim().take(120).replace(Regex("\\s+"), " ")
        val clean = body.trim().removePrefix("\uFEFF").let { b -> val i = b.indexOfFirst { it == '{' || it == '[' }; if (i > 0) b.substring(i) else b }
        val parsed: Any = try { JSONTokener(clean).nextValue() } catch (e: Exception) { throw IOException("Respons Webtoon bukan JSON: $snippet") }
        if (parsed !is JSONObject && parsed !is JSONArray) throw IOException("Respons Webtoon bukan JSON: $snippet")
        if (parsed is JSONObject && (parsed.opt("success") == false || parsed.opt("status") == false)) {
            throw IOException(parsed.str("message", "error") ?: "Webtoon error")
        }
        cache[ck] = now to parsed
        parsed
    }

    // ---------------------------------------------------------------- parser longgar

    private val TITLE = arrayOf("title", "name", "titleName")
    private val LINK = arrayOf("url", "link", "href", "path", "slug", "id")
    private val COVER = arrayOf("cover", "thumbnail", "thumb", "image", "img", "poster", "thumbnailUrl", "imageUrl", "image_url")
    private val CH_KEYS = arrayOf("chapters", "episodes", "episode", "chapterList", "episodeList", "list", "items", "data", "result")
    private val IMG_KEYS = arrayOf("images", "pages", "panels", "imgs", "result", "data", "list")

    private fun JSONObject.str(vararg keys: String): String? {
        for (k in keys) {
            if (!has(k) || isNull(k)) continue
            when (val v = opt(k)) {
                is String -> if (v.isNotBlank()) return v.trim()
                is Number -> return v.toString()
            }
        }
        return null
    }

    private fun fixUrl(u: String?): String? {
        if (u.isNullOrBlank()) return null
        val s = if (u.startsWith("//")) "https:$u" else u
        return s.takeIf { it.startsWith("http") }
    }

    private fun coverOf(o: JSONObject): String? {
        for (k in COVER) {
            when (val v = o.opt(k)) {
                is String -> fixUrl(v)?.let { return it }
                is JSONObject -> fixUrl(v.str("url", "src"))?.let { return it }
            }
        }
        return null
    }

    private fun tagsOf(o: JSONObject): List<String> {
        for (k in arrayOf("genres", "genre", "tags", "categories", "category")) {
            when (val v = o.opt(k)) {
                is JSONArray -> {
                    val l = ArrayList<String>()
                    for (i in 0 until v.length()) {
                        when (val e = v.opt(i)) {
                            is String -> if (e.isNotBlank()) l.add(e.trim())
                            is JSONObject -> e.str("name", "title")?.let { l.add(it) }
                        }
                    }
                    if (l.isNotEmpty()) return l.take(8)
                }
                is String -> if (v.isNotBlank()) return v.split(',', '/').map { it.trim() }.filter { it.isNotEmpty() }.take(8)
            }
        }
        return emptyList()
    }

    private fun isItem(o: JSONObject) = o.str(*TITLE) != null && o.str(*LINK) != null

    private fun toManga(o: JSONObject): Manga? {
        val title = o.str(*TITLE) ?: return null
        val link = o.str(*LINK) ?: return null
        return Manga(
            id = PREFIX + link, title = title, cover = coverOf(o),
            desc = o.str("description", "desc", "synopsis", "summary").orEmpty(),
            author = o.str("author", "creator", "writer").orEmpty(),
            tags = tagsOf(o), status = o.str("status").orEmpty(),
            origLang = "ko", sourceId = SRC
        )
    }

    /** Kumpulin semua objek yang kelihatan seperti "judul + link" di mana pun posisinya di JSON */
    private fun walkItems(x: Any?, out: MutableList<JSONObject>, depth: Int = 0) {
        if (depth > 6) return
        when (x) {
            is JSONArray -> for (i in 0 until x.length()) walkItems(x.opt(i), out, depth + 1)
            is JSONObject -> if (isItem(x)) out.add(x) else for (k in x.keys()) walkItems(x.opt(k), out, depth + 1)
        }
    }

    private fun collect(root: Any): List<Manga> {
        val objs = ArrayList<JSONObject>()
        walkItems(root, objs)
        return objs.mapNotNull { toManga(it) }.distinctBy { it.id }
    }

    /** Array pertama di bawah salah satu nama kunci (cari ke dalam). anyType=false: elemennya harus objek */
    private fun findArr(x: Any?, names: Array<String>, anyType: Boolean, depth: Int = 0): JSONArray? {
        if (depth > 5) return null
        when (x) {
            is JSONObject -> {
                for (n in names) {
                    val v = x.opt(n)
                    if (v is JSONArray && v.length() > 0 && (anyType || v.opt(0) is JSONObject)) return v
                }
                for (k in x.keys()) findArr(x.opt(k), names, anyType, depth + 1)?.let { return it }
            }
            is JSONArray -> for (i in 0 until x.length()) findArr(x.opt(i), names, anyType, depth + 1)?.let { return it }
        }
        return null
    }

    private fun findStr(x: Any?, vararg keys: String, depth: Int = 0): String? {
        if (depth > 3 || x !is JSONObject) return null
        x.str(*keys)?.let { return it }
        for (k in x.keys()) findStr(x.opt(k), *keys, depth = depth + 1)?.let { return it }
        return null
    }

    private fun walkStrings(x: Any?, out: MutableList<String>, depth: Int = 0) {
        if (depth > 6) return
        val img = Regex("(?i)\\.(jpe?g|png|webp|gif)(\\?|$)|pstatic\\.net")
        when (x) {
            is String -> if (x.startsWith("http") && img.containsMatchIn(x)) out.add(x)
            is JSONArray -> for (i in 0 until x.length()) walkStrings(x.opt(i), out, depth + 1)
            is JSONObject -> for (k in x.keys()) walkStrings(x.opt(k), out, depth + 1)
        }
    }

    private fun isoOf(s: String?): String {
        if (s.isNullOrBlank()) return ""
        if (Regex("^\\d{4}-\\d{2}-\\d{2}T.*(Z|[+-]\\d{2}:?\\d{2})$").matches(s)) return s
        if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s)) return "${s}T00:00:00Z"
        return ""
    }

    private fun toChapter(o: JSONObject, mangaId: String): MChapter? {
        val link = o.str("url", "link", "href", "path", "slug", "id") ?: return null
        val title = o.str("title", "name", "episodeTitle").orEmpty()
        val num = o.str("number", "chapter", "episode", "no", "episodeNo")
            ?: Regex("(?i)(?:#|ep(?:isode)?\\.?\\s*|ch(?:apter)?\\.?\\s*)(\\d+(?:\\.\\d+)?)").find(title)?.groupValues?.get(1)
        return MChapter(
            id = PREFIX + link, num = num, vol = null, title = title,
            lang = "en", group = "Webtoon", pages = 0,
            publishAt = isoOf(o.str("date", "published", "publishedAt", "published_at", "created_at", "createdAt", "updatedAt")),
            mangaId = mangaId
        )
    }

    // ---------------------------------------------------------------- yang dipakai MangaHub

    suspend fun home(): List<Manga> = collect(get("home"))

    suspend fun search(q: String, page: Int = 1): List<Manga> =
        collect(get("search", "q" to q, "page" to page.toString()))

    private val pageOf = ConcurrentHashMap<String, Int>()

    /** Beranda/jelajah = isi /home. Cari atau genre = /search (genre dicari sebagai kata kunci). */
    suspend fun list(q: MQuery, offset: Int): MPage {
        val term = q.title?.takeIf { it.isNotBlank() } ?: q.genre?.takeIf { it.isNotBlank() }
        if (term == null) {
            if (offset > 0) return MPage(emptyList(), offset)
            val items = home()
            return MPage(items, items.size)
        }
        val page = if (offset == 0) 1 else (pageOf[term] ?: 1) + 1
        pageOf[term] = page
        if (pageOf.size > 60) pageOf.clear()
        val items = search(term, page)
        return if (items.isEmpty()) MPage(emptyList(), offset) else MPage(items, offset + items.size + 1)
    }

    suspend fun detail(m: Manga): Manga {
        val root = get("detail", "url" to m.id.removePrefix(PREFIX))
        val top = root as? JSONObject ?: return m
        val d = top.optJSONObject("data") ?: top.optJSONObject("result") ?: top
        return m.copy(
            title = d.str(*TITLE) ?: m.title,
            cover = coverOf(d) ?: m.cover,
            desc = d.str("description", "desc", "synopsis", "summary") ?: m.desc,
            author = d.str("author", "creator", "writer") ?: m.author,
            tags = tagsOf(d).ifEmpty { m.tags },
            status = d.str("status") ?: m.status
        )
    }

    /** Daftar bab, urut dari yang paling lama (UI yang membaliknya). Ikut cursor sampai habis. */
    suspend fun chapters(m: Manga, onPartial: (List<MChapter>) -> Unit): List<MChapter> {
        val url = m.id.removePrefix(PREFIX)
        val out = ArrayList<MChapter>()
        val seen = HashSet<String>()
        var cursor: String? = null
        var guard = 0
        do {
            val cur = cursor
            val root = if (cur == null) get("detail", "url" to url) else get("detail", "url" to url, "cursor" to cur)
            val arr = findArr(root, CH_KEYS, false)
            var added = 0
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    val ch = toChapter(c, m.id) ?: continue
                    if (seen.add(ch.id)) { out.add(ch); added++ }
                }
            }
            if (added > 0) onPartial(out.toList())
            val next = findStr(root, "next_cursor", "nextCursor", "cursor", "next")
            cursor = if (added > 0 && next != null && next != cur) next else null
            guard++
        } while (cursor != null && guard < 40)

        return if (out.all { it.num != null }) out.sortedBy { it.num?.toFloatOrNull() ?: -1f } else out.asReversed()
    }

    suspend fun pages(c: MChapter): List<String> {
        val root = get("read", "url" to c.id.removePrefix(PREFIX))
        val list = ArrayList<String>()
        val arr = findArr(root, IMG_KEYS, true)
        if (arr != null) {
            for (i in 0 until arr.length()) {
                when (val v = arr.opt(i)) {
                    is String -> list.add(v)
                    is JSONObject -> v.str("url", "src", "image", "img")?.let { list.add(it) }
                }
            }
        }
        if (list.isEmpty()) walkStrings(root, list)
        return list.mapNotNull { fixUrl(it) }.distinct()
    }
}
