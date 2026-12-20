package com.lexiaa.music

import android.content.Context
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =====================================================================================
//  DOUJIN (18+)  lewat API Sylvatica: /api/nsfw/doujin-{search,detail,chapter}
//  Kunci = BuildConfig.SYLVATICA_API_KEY (GitHub Secret SYLVATICA_API_KEY, sama kayak NekoPoi).
//  Dipasang di Beranda Manga sebagai jenis bacaan "Doujin" di samping Webtoon, di belakang gerbang umur 18+.
//
//  Bentuk respons (dari contoh): {success, data, ...}
//   search  : data = [ {id, slug, title, cover_url, rating, status, type, updated_at, manga_genres[], chapters[{id, chapter_number, created_at}]} ]
//   detail  : data = { ..., description, chapters[{id, chapter_number, title, created_at}] }  (param: slug)
//   chapter : data = { content_urls[], chapter_number, next_id, prev_id }                    (param: id = id bab)
//  URL gambar bab ditandatangani & kedaluwarsa 24 jam, jadi pages() selalu minta yang baru (cache pendek).
//  Daftar beranda = pencarian dengan kata kunci kosong (kalau API menolak kosong, dicoba "a").
// =====================================================================================

object Doujin {
    const val SRC = "doujin"
    const val PREFIX = "dj:"
    /** Penanda di MQuery.origLang / MKind.langs buat bilang "ini jenis Doujin" */
    const val MARK = "doujin"
    val LANGS: List<String> = listOf(MARK)
    private const val TAG = "Doujin"
    private const val BASE = "https://sylvatica.cloud/api/nsfw"
    private const val PAGE = 20

    fun isKind(langs: List<String>) = langs.size == 1 && langs[0] == MARK

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val gate = Semaphore(3)
    private val cache = ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private var dir: File? = null
    /** dipanggil dari UI: cache disk supaya kuota API (±60 request) nggak habis; bertahan setelah aplikasi ditutup */
    fun init(ctx: Context) { if (dir == null) dir = File(ctx.applicationContext.cacheDir, "doujin").apply { mkdirs() } }
    private fun diskFile(ck: String): File? = dir?.let { File(it, ck.hashCode().toUInt().toString(16) + ck.length) }
    private val H6 = 6 * 3_600_000L
    private val H12 = 12 * 3_600_000L

    /** header buat gambar bab: CDN-nya (presigned) biasanya nolak User-Agent bawaan / tanpa Referer */
    const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    fun isImage(url: String): Boolean = url.contains("X-Amz-Signature") || runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("").endsWith("desu.pics") || url.contains("desu.xxx")
    /** CDN gambar (desu.pics) cuma melayani yang datang dari situs aslinya */
    fun referer(url: String): String = "https://doujin.desu.xxx/"
    private val ratings = ConcurrentHashMap<String, Double>()

    // ---------------------------------------------------------------- HTTP

    private suspend fun get(path: String, ttl: Long, vararg q: Pair<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val key = BuildConfig.SYLVATICA_API_KEY.trim()
        val ck = path + "|" + q.joinToString("&") { it.first + "=" + it.second }
        val now = System.currentTimeMillis()
        if (ttl > 0) cache[ck]?.let { (t, b) -> if (now - t < ttl) return@withContext b }
        val df = diskFile(ck)
        if (ttl > 0 && df != null && df.exists() && now - df.lastModified() < ttl) {
            runCatching { JSONObject(df.readText()) }.getOrNull()?.let { cache[ck] = df.lastModified() to it; return@withContext it }
        }
        // 1) API asli situsnya (doujin.desu.xxx/api): tanpa key, tanpa kuota. 2) Sylvatica (berkuota) cuma cadangan.
        var nativeErr: Exception? = null
        val nat = try { native(path, q) } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Exception) { nativeErr = e; null }
        if (nat != null) {
            if (ttl > 0) { cache[ck] = now to nat; runCatching { df?.writeText(nat.toString()) } }
            return@withContext nat
        }
        val body = try {
            if (key.isBlank()) throw IOException("Situs Doujin nggak bisa dibuka (${nativeErr?.message}) dan SYLVATICA_API_KEY kosong")
            val url = "$BASE/$path".toHttpUrl().newBuilder().apply {
                q.forEach { addQueryParameter(it.first, it.second) }
                addQueryParameter("apikey", key)
            }.build()
            gate.withPermit {
                client.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
                    val s = r.body?.string().orEmpty()
                    if (r.code == 401 || r.code == 403) throw IOException("Kunci API ditolak (HTTP ${r.code})")
                    if (r.code == 429) throw IOException("Kuota API habis (HTTP 429)")
                    if (!r.isSuccessful) throw IOException("Doujin HTTP ${r.code}")
                    s
                }
            }
        } catch (e: java.util.concurrent.CancellationException) { throw e }
        catch (e: IOException) {
            // gagal / kuota habis: pakai cache lama (walau kedaluwarsa) daripada kosong
            val old = if (df != null && df.exists()) runCatching { JSONObject(df.readText()) }.getOrNull() else null
            if (old != null) return@withContext old
            throw e
        }
        if (body.isBlank()) throw IOException("Doujin kosong")
        val json = try { JSONObject(body.trim().removePrefix("\uFEFF")) } catch (e: Exception) { throw IOException("Respons Doujin bukan JSON") }
        if (json.has("success") && !json.optBoolean("success", true)) throw IOException(s(json, "message").ifBlank { "Doujin error" })
        if (!json.has("data") || json.isNull("data")) throw IOException(s(json, "message").ifBlank { "Respons tanpa data" })
        Log.d(TAG, "$path -> ${body.take(160)}")
        if (ttl > 0) { cache[ck] = now to json; runCatching { df?.writeText(body) } }
        json
    }

    private const val SITE = "https://doujin.desu.xxx"

    /** Panggil API internal situs (dipakai front-end mereka sendiri). Hasil dibungkus {data: ...} biar bentuknya sama dengan Sylvatica. */
    private suspend fun native(path: String, q: Array<out Pair<String, String>>): JSONObject {
        val m = q.toMap()
        val url = when (path) {
            "doujin-search" -> "$SITE/api/manga".toHttpUrl().newBuilder().apply {
                if (!m["query"].isNullOrBlank()) addQueryParameter("search", m["query"])
                addQueryParameter("type", "doujinshi,manga")
                addQueryParameter("sort", "latest_chapter")
                addQueryParameter("limit", m["limit"] ?: "20")
                addQueryParameter("offset", m["offset"] ?: "0")
            }.build()
            "doujin-detail" -> "$SITE/api/manga/${java.net.URLEncoder.encode(m["slug"].orEmpty(), "UTF-8")}".toHttpUrl()
            "doujin-chapter" -> "$SITE/api/chapters/${java.net.URLEncoder.encode(m["id"].orEmpty(), "UTF-8")}".toHttpUrl()
            else -> throw IOException("endpoint tak dikenal")
        }
        val body = gate.withPermit {
            client.newCall(
                Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", UA)
                    .header("Referer", "$SITE/").header("Origin", SITE).build()
            ).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Situs Doujin HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
        }.trim().removePrefix("\uFEFF")
        if (!body.startsWith("[") && !body.startsWith("{")) throw IOException("Situs Doujin balas bukan JSON")
        val out = JSONObject()
        if (body.startsWith("[")) out.put("data", JSONArray(body))
        else {
            val o = JSONObject(body)
            if (o.has("error") && !o.has("id") && !o.has("slug")) throw IOException(o.optString("error"))
            out.put("data", o)
        }
        Log.d(TAG, "native $path -> ${body.take(120)}")
        return out
    }

    private fun s(o: JSONObject, k: String): String = if (o.isNull(k)) "" else o.optString(k).trim()

    // ---------------------------------------------------------------- parser

    private fun numOf(o: JSONObject): String? {
        if (!o.has("chapter_number") || o.isNull("chapter_number")) return null
        val d = o.optDouble("chapter_number", Double.NaN)
        if (d.isNaN()) return s(o, "chapter_number").ifBlank { null }
        return if (d == Math.floor(d)) d.toInt().toString() else d.toString()
    }

    private fun tagsOf(o: JSONObject): List<String> {
        val tl = s(o, "term_list") // format situs asli: "nama:jenis:slug|nama:jenis:slug"
        if (tl.isNotBlank()) return tl.split("|").map { it.split(":") }.filter { it.getOrNull(1) == "genre" }.map { it[0].trim() }.filter { it.isNotBlank() }.take(10)
        val g = o.optJSONArray("manga_genres") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until g.length()) g.optJSONObject(i)?.optJSONObject("genres")?.let { n -> s(n, "name").takeIf { it.isNotBlank() }?.let { out.add(it) } }
        return out.take(10)
    }

    private fun toManga(o: JSONObject): Manga? {
        val slug = s(o, "slug"); val title = s(o, "title")
        if (slug.isBlank() || title.isBlank()) return null
        if (o.has("rating") && !o.isNull("rating")) ratings[PREFIX + slug] = o.optDouble("rating", 0.0)
        return Manga(
            id = PREFIX + slug, title = title, cover = s(o, "cover_url").ifBlank { null },
            desc = s(o, "description"), tags = tagsOf(o),
            status = s(o, "status").replaceFirstChar { it.uppercase() },
            origLang = "ja", sourceId = SRC
        )
    }

    private fun toChapter(o: JSONObject, mangaId: String): MChapter? {
        val id = s(o, "id"); if (id.isBlank()) return null
        return MChapter(
            id = PREFIX + id, num = numOf(o), vol = null, title = s(o, "title"),
            lang = "id", group = "Doujin", pages = 0, publishAt = s(o, "created_at"), mangaId = mangaId
        )
    }

    // ---------------------------------------------------------------- yang dipakai MangaHub

    private class Hit(val manga: Manga, val updated: String, val last: MChapter?)

    private suspend fun searchRaw(q: String, offset: Int, limit: Int): List<Hit> {
        val arr = get("doujin-search", H6, "query" to q, "limit" to limit.toString(), "offset" to offset.toString()).optJSONArray("data")
            ?: return emptyList()
        val out = ArrayList<Hit>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val m = toManga(o) ?: continue
            val chs = o.optJSONArray("chapters")
            var best: JSONObject? = null; var bestNum = -1.0
            if (chs != null) for (k in 0 until chs.length()) {
                val c = chs.optJSONObject(k) ?: continue
                val n = c.optDouble("chapter_number", -1.0)
                if (best == null || n > bestNum) { best = c; bestNum = n }
            }
            out.add(Hit(m, s(o, "updated_at"), best?.let { toChapter(it, m.id) }))
        }
        return out
    }

    /** Kata kunci kosong = "semua judul". Kalau API menolak kosong, dicoba huruf "a". */
    private suspend fun browseRaw(term: String?, offset: Int, limit: Int): List<Hit> {
        if (!term.isNullOrBlank()) return searchRaw(term.trim(), offset, limit)
        val r = try { searchRaw("", offset, limit) } catch (e: IOException) { emptyList() }
        return if (r.isNotEmpty() || offset > 0) r else searchRaw("a", offset, limit)
    }

    suspend fun home(): List<Manga> = browseRaw(null, 0, 40).sortedByDescending { it.updated }.map { it.manga }

    suspend fun latest(want: Int): List<LatestItem> =
        browseRaw(null, 0, 40).sortedByDescending { it.updated }
            .mapNotNull { h -> h.last?.let { LatestItem(h.manga, it) } }.take(want)

    /** Beranda/jelajah = semua judul; cari/genre = kata kunci. Pagination pakai offset API. */
    suspend fun list(q: MQuery, offset: Int): MPage {
        val term = q.title?.takeIf { it.isNotBlank() } ?: q.genre?.takeIf { it.isNotBlank() }
        val hits = browseRaw(term, offset, PAGE)
        val items = hits.map { it.manga }
        return if (hits.size < PAGE) MPage(items, offset + items.size) else MPage(items, offset + items.size + 1)
    }

    suspend fun detail(m: Manga): Manga {
        val d = get("doujin-detail", H6, "slug" to m.id.removePrefix(PREFIX)).optJSONObject("data") ?: return m
        if (d.has("rating") && !d.isNull("rating")) ratings[m.id] = d.optDouble("rating", 0.0)
        return m.copy(
            title = s(d, "title").ifBlank { m.title },
            cover = s(d, "cover_url").ifBlank { null } ?: m.cover,
            desc = s(d, "description").ifBlank { s(d, "alt_titles") }.ifBlank { m.desc },
            tags = tagsOf(d).ifEmpty { m.tags },
            status = s(d, "status").replaceFirstChar { it.uppercase() }.ifBlank { m.status }
        )
    }

    fun rating(m: Manga): Double? = ratings[m.id]?.takeIf { it > 0 }

    /** Urut dari bab paling lama (UI yang membaliknya) */
    suspend fun chapters(m: Manga, onPartial: (List<MChapter>) -> Unit): List<MChapter> {
        val arr = get("doujin-detail", H6, "slug" to m.id.removePrefix(PREFIX)).optJSONObject("data")?.optJSONArray("chapters")
            ?: return emptyList()
        val out = ArrayList<MChapter>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.takeIf { it.optBoolean("is_honeypot", false).not() }?.let { c -> toChapter(c, m.id)?.let { out.add(it) } }
        val sorted = if (out.all { it.num != null }) out.sortedBy { it.num?.toFloatOrNull() ?: -1f } else out.asReversed()
        onPartial(sorted)
        return sorted
    }

    suspend fun pages(c: MChapter): List<String> {
        val arr = get("doujin-chapter", H12, "id" to c.id.removePrefix(PREFIX)).optJSONObject("data")?.optJSONArray("content_urls")
            ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.startsWith("http") }?.let { out.add(it) }
        return out
    }
}
