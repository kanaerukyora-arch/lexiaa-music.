package com.lexiaa.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.util.concurrent.TimeUnit

// =====================================================================================
//  NONTON DRACIN - lapisan data
//  Port dari script Node.js "DracinScraper" (Khafa / dracinema.com).
//  BEDA dari script aslinya: TIDAK ADA data cadangan palsu. Kalau situs gagal, error-nya
//  ditampilkan apa adanya (dan "Salin log" menyalin catatan request terakhir).
//  Perbaikan dari script asli:
//   - regex self.__next_f.push dibenerin (di script asli kerusakan "$$$" bikin stream nggak pernah ketemu)
//   - link /play/ nggak diasumsikan berakhiran nomor episode
// =====================================================================================

class DracinException(msg: String) : IOException(msg)

data class Drama(val id: String, val title: String, val cover: String?, val intro: String, val url: String, val epCount: Int = 0)
data class DEpisode(val url: String, val label: String)
data class DGenre(val name: String, val slug: String)
data class DDetail(val drama: Drama, val genres: List<DGenre>, val episodes: List<DEpisode>)
data class DCatalog(val items: List<Drama>, val genres: List<DGenre>)
data class DStream(val url: String, val quality: Int, val cdn: String?) {
    val hls: Boolean get() = url.contains(".m3u8", ignoreCase = true)
    val label: String get() = (if (quality > 0) "${quality}p" else "Auto") + (cdn?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
}

object Dracin {
    const val BASE = "https://dracinema.com"
    const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    const val API_KEY = "xb3MdwdLrZrpaDXvrLLwfP=="

    private val jar = object : okhttp3.CookieJar {
        private val store = HashMap<String, MutableList<okhttp3.Cookie>>()
        @Synchronized override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
            val l = store.getOrPut(url.host) { ArrayList() }
            for (c in cookies) { l.removeAll { it.name == c.name }; l.add(c) }
        }
        @Synchronized override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> =
            store[url.host].orEmpty().filter { it.matches(url) }
    }

    private val client = OkHttpClient.Builder().cookieJar(jar)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).followRedirects(true).build()

    private val logs = java.util.ArrayDeque<String>()
    @Synchronized fun note(s: String) { logs.addLast(s.take(1500)); while (logs.size > 60) logs.removeFirst() }
    @Synchronized fun dump(): String = logs.joinToString("\n")

    private suspend fun get(url: String, api: Boolean = false, log: Boolean = true): String = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url).header("User-Agent", UA)
        if (api) b.header("Referer", "$BASE/").header("X-API-Key", API_KEY).header("Accept", "application/json, text/plain, */*")
        else b.header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8").header("Accept-Language", "id-ID,id;q=0.9,en;q=0.5")
        client.newCall(b.build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (log) note("GET $url -> ${r.code}, ${body.length} B: ${body.replace(Regex("\\s+"), " ").take(120)}")
            if (!r.isSuccessful) throw DracinException("Situs membalas HTTP ${r.code}")
            body
        }
    }

    private fun abs(u: String?): String? {
        val s = u?.trim().orEmpty()
        if (s.isEmpty()) return null
        return when {
            s.startsWith("http") -> s
            s.startsWith("//") -> "https:$s"
            s.startsWith("/") -> BASE + s
            else -> "$BASE/$s"
        }
    }

    private fun cleanTitle(t: String): String = t
        .replace(Regex("\\s+Full\\s+Episode\\s+Subtitle\\s+Indonesia\\s+-\\s+Dracinema", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s+Sub\\s+Indo\\s+-\\s+Dracinema", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s+-\\s+Dracinema", RegexOption.IGNORE_CASE), "")
        .trim()

    private fun slugOf(t: String): String = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        .replace(Regex("[^a-z0-9]+"), "-").trim('-')

    /** "/movie/<slug>-<id>" -> id */
    private fun idOf(path: String): String = path.substringAfterLast('/').substringAfterLast('-')

    // ------------------------------------------------------------------ cari (API resmi situs, pakai X-API-Key)
    suspend fun search(keyword: String): List<Drama> {
        val k = keyword.trim()
        if (k.isEmpty()) return emptyList()
        val body = get("$BASE/api/search?keyword=${java.net.URLEncoder.encode(k, "UTF-8")}", api = true)
        val arr: JSONArray = try { JSONObject(body).optJSONArray("data") ?: JSONArray() }
        catch (e: Exception) { throw DracinException("Balasan pencarian bukan JSON") }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("originalBookId").ifBlank { o.optString("id") }
            val title = cleanTitle(Jsoup.parse(o.optString("bookName")).text())
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            Drama(
                id = id, title = title, cover = abs(o.optString("cover")),
                intro = Jsoup.parse(o.optString("introduction")).text(),
                url = "/movie/${slugOf(title)}-$id", epCount = o.optInt("chapterCount", 0)
            )
        }
    }

    // ------------------------------------------------------------------ beranda & genre (HTML: kartu <a href="/movie/..">)
    private fun cards(doc: Document): List<Drama> {
        val seen = HashSet<String>()
        val out = ArrayList<Drama>()
        for (a in doc.select("a[href^=/movie/]")) {
            val href = a.attr("href").substringBefore('?')
            val id = idOf(href)
            if (id.isBlank() || !seen.add(id)) continue
            val img = a.selectFirst("img")
            val title = cleanTitle((img?.attr("alt").orEmpty()).ifBlank { a.text() })
            if (title.isBlank()) continue
            val src = img?.attr("src").orEmpty().ifBlank { img?.attr("data-src").orEmpty() }
            out.add(Drama(id, title, abs(src), "", href))
        }
        return out
    }

    private fun genres(doc: Document): List<DGenre> {
        val seen = HashSet<String>()
        return doc.select("a[href^=/genre/]").mapNotNull { a ->
            val slug = a.attr("href").removePrefix("/genre/").substringBefore('?').trim('/')
            val name = a.text().trim()
            if (slug.isBlank() || name.isBlank() || !seen.add(slug)) null else DGenre(name, slug)
        }
    }

    suspend fun catalog(genreSlug: String? = null): DCatalog {
        val path = if (genreSlug == null) "/" else "/genre/$genreSlug"
        val doc = Jsoup.parse(get(BASE + path), BASE)
        val items = cards(doc)
        if (items.isEmpty()) throw DracinException("Daftar kosong: susunan halaman situs mungkin berubah")
        return DCatalog(items, genres(doc))
    }

    // ------------------------------------------------------------------ detail drama
    suspend fun detail(path: String, fallback: Drama): DDetail {
        val p = if (path.startsWith("/movie/")) path else "/movie/$path"
        val doc = Jsoup.parse(get(BASE + p), BASE)
        val title = cleanTitle(
            doc.select("h1").map { it.text().trim() }.firstOrNull { it.isNotBlank() && !it.equals("Dracinema", true) }
                ?: doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty()
        ).ifBlank { fallback.title }
        val cover = abs(doc.selectFirst("meta[property=og:image]")?.attr("content")) ?: fallback.cover

        var synopsis = doc.select("p[itemprop=description]").text().trim()
        if (synopsis.isBlank()) {
            val h = doc.select("h2").firstOrNull { it.text().trim() == "Sinopsis" }
            var sib = h?.nextElementSibling()
            while (sib != null && sib.tagName() != "h2") {
                val t = sib.text().trim()
                if (t.length > synopsis.length) synopsis = t
                sib = sib.nextElementSibling()
            }
        }
        if (synopsis.isBlank()) synopsis = fallback.intro

        val seen = HashSet<String>()
        val eps = ArrayList<DEpisode>()
        for (a in doc.select("a[href*=/play/]")) {
            val href = a.attr("href").substringBefore('#')
            if (href.isBlank() || !seen.add(href)) continue
            eps.add(DEpisode(href, "Eps ${eps.size + 1}"))
        }
        note("detail $p: ${eps.size} link /play/, contoh: ${eps.take(3).joinToString { it.url }}")
        return DDetail(fallback.copy(title = title, cover = cover, intro = synopsis), genres(doc), eps)
    }

    // ------------------------------------------------------------------ link video (API /api/playback)
    // Alur dari kode situs (4199-*.js):  POST /api/playback  {movieKey, episode}
    //   -> { token: "..." }  -> token didekode -> { kind:"ok", data:{detail:{videoUrls:[...]}}, subtitle, providerCode }
    //   kind lain: "login_required" | "vip_required" | "unreleased".
    // Video HLS lewat proxy situs: /api/hlsq/<angka>.m3u8?u=...  (player wajib kirim X-API-Key, lihat DracinUi.kt)

    private fun postJson(path: String, body: JSONObject, origin: String, referer: String, fetchMeta: Boolean): Pair<Int, String> {
        val rb = Request.Builder().url(BASE + path)
            .header("User-Agent", UA).header("Referer", referer).header("Origin", origin)
            .header("X-API-Key", API_KEY).header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "id-ID,id;q=0.9,en;q=0.5")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
        if (fetchMeta) rb.header("Sec-Fetch-Site", "same-origin").header("Sec-Fetch-Mode", "cors").header("Sec-Fetch-Dest", "empty")
            .header("Sec-CH-UA-Mobile", "?1").header("Sec-CH-UA-Platform", "\"Android\"")
        client.newCall(rb.build()).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            note("POST $path origin=$origin meta=$fetchMeta ${body} -> ${r.code} (${r.request.url.host}), ${txt.length} B: ${txt.replace(Regex("\\s+"), " ").take(400)}")
            return r.code to txt
        }
    }

    private fun b64(s: String): String? = runCatching {
        val t = s.trim().replace('-', '+').replace('_', '/')
        var bytes = android.util.Base64.decode(t, android.util.Base64.DEFAULT)
        if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())
            bytes = java.util.zip.GZIPInputStream(bytes.inputStream()).readBytes()
        String(bytes, Charsets.UTF_8)
    }.getOrNull()

    /** Dekode `token` ke JSONObject: coba JSON langsung, base64(+gzip), JWT (bagian tengah), dan beberapa varian. */
    private fun decodeToken(tok: Any?): JSONObject? {
        if (tok is JSONObject) return tok
        val t = (tok as? String)?.trim().orEmpty()
        if (t.isEmpty()) return null
        val cands = ArrayList<String>()
        val parts = t.split('.')
        if (parts.size >= 2) b64(parts[1])?.let { cands.add(it) }   // JWT: payload = bagian tengah
        cands.add(t)
        cands.add(t.removePrefix("\"").removeSuffix("\""))
        b64(t)?.let { cands.add(it) }
        if (parts.size >= 2) for (x in parts) b64(x)?.let { cands.add(it) }
        if (t.contains(':')) b64(t.substringAfter(':'))?.let { cands.add(it) }
        for (c in cands.toList()) b64(c)?.let { cands.add(it) }
        val parsed = cands.mapNotNull { c -> runCatching { JSONObject(c.trim()) }.getOrNull() }
        // utamakan objek yang punya isi (kind/data), bukan header JWT {alg,typ}
        return parsed.firstOrNull { it.has("kind") || it.has("data") || it.has("videoUrls") } ?: parsed.firstOrNull { !it.has("alg") }
    }

    /** Cari array `videoUrls` di mana pun posisinya dalam JSON. */
    private fun findVideoUrls(o: Any?): JSONArray? {
        when (o) {
            is JSONObject -> {
                o.optJSONArray("videoUrls")?.let { return it }
                for (k in o.keys()) findVideoUrls(o.opt(k))?.let { return it }
            }
            is JSONArray -> for (i in 0 until o.length()) findVideoUrls(o.opt(i))?.let { return it }
        }
        return null
    }

    private fun parseVideoUrls(arr: JSONArray): List<DStream> {
        val out = ArrayList<DStream>()
        for (i in 0 until arr.length()) {
            val e = arr.opt(i)
            if (e is String) { (if (e.startsWith("/") && !e.startsWith("//")) "https://www.dracinema.com$e" else abs(e))?.let { out.add(DStream(it, 0, null)) }; continue }
            val o = e as? JSONObject ?: continue
            val raw = listOf("url", "videoUrl", "src", "playUrl", "link").map { o.optString(it) }.firstOrNull { it.isNotBlank() } ?: continue
            val u = if (raw.startsWith("/") && !raw.startsWith("//")) "https://www.dracinema.com$raw" else abs(raw) ?: continue
            val q = o.optInt("quality", o.optInt("definition", o.optInt("resolution", 0)))
            val cdn = listOf("cdn", "provider", "name").map { o.optString(it) }.firstOrNull { it.isNotBlank() && it != "null" }
            out.add(DStream(u, q, cdn))
        }
        return out
    }

    /** Resolusi pemutaran lewat API. Lempar DracinException kalau situs minta login/VIP/belum rilis; null kalau gagal teknis (lanjut ke cadangan). */
    private suspend fun streamFromApi(playPath: String): List<DStream>? = withContext(Dispatchers.IO) {
        val parts = playPath.removePrefix("/play/").substringBefore('?').trim('/').split('/')
        val key = parts.firstOrNull().orEmpty()
        val epStr = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "1"
        if (key.isBlank()) return@withContext null
        val ep: Any = epStr.toIntOrNull() ?: epStr
        val pageUrl = BASE + playPath
        val origins = listOf(BASE, "https://www.dracinema.com")
        var code = 0; var txt = ""
        var warmed = false
        loop@ for (attempt in 0..3) {
            val origin = origins[(attempt + 1) % 2]
            val meta = true
            if (!warmed) { warmed = true; runCatching { get(pageUrl) } }   // ambil cookie dari halaman episode
            val referer = pageUrl
            val r = try { postJson("/api/playback", JSONObject().put("movieKey", key).put("episode", ep), origin, referer, meta) }
                    catch (e: Exception) { note("POST /api/playback error: ${e.message}"); return@withContext null }
            code = r.first; txt = r.second
            if (code in 200..299) break@loop
            if (!txt.contains("origin_refused")) break@loop
        }
        run {
            if (code !in 200..299) return@withContext null
            val resp = runCatching { JSONObject(txt) }.getOrNull() ?: run { note("playback: balasan bukan JSON"); return@withContext null }
            val tokObj = resp.opt("token")
            val dec = decodeToken(tokObj) ?: (if (resp.has("data") || resp.has("kind")) resp else null)
            if (dec == null) {
                note("playback: token TIDAK bisa didekode (bukan json/base64/jwt). token[0..160]=${resp.optString("token").take(160)}")
                return@withContext null
            }
            note("playback: token terdekode, kunci=${dec.keys().asSequence().toList()} kind=${dec.optString("kind")} provider=${dec.optString("providerCode")} melolo=${dec.optBoolean("needsMeloloServiceWorker")}")
            when (dec.optString("kind")) {
                "login_required" -> throw DracinException("Episode ini butuh login di dracinema.com")
                "vip_required" -> throw DracinException("Episode ini khusus VIP di dracinema.com")
                "unreleased" -> throw DracinException("Episode ini belum dirilis")
            }
            val arr = findVideoUrls(dec)
            if (arr == null || arr.length() == 0) { note("playback: videoUrls kosong. isi=${dec.toString().take(500)}"); return@withContext null }
            val list = parseVideoUrls(arr)
            note("playback: ${list.size} stream, contoh: ${list.take(2).joinToString { it.url.take(120) }}")
            if (list.isNotEmpty()) return@withContext list.distinctBy { it.url }.sortedByDescending { it.quality }
        }
        null
    }

    suspend fun stream(playPath: String): List<DStream> {
        val p = if (playPath.startsWith("/play/")) playPath else "/play/${playPath.trimStart('/')}"
        streamFromApi(p)?.let { return it }
        return streamFromHtml(p)   // cadangan lama (sekaligus menulis diagnosa ke log)
    }

    // ------------------------------------------------------------------ cadangan: link video dari HTML halaman
    private val flight = Regex("self\\.__next_f\\.push\\(\\[\\d+,\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\]\\)", RegexOption.DOT_MATCHES_ALL)

    private suspend fun streamFromHtml(p: String): List<DStream> {
        val html = get(BASE + p)

        // gabungkan semua potongan data Next.js (string literal JS -> dekode lewat parser JSON)
        val merged = StringBuilder()
        for (m in flight.findAll(html)) {
            val raw = m.groupValues[1]
            merged.append(runCatching { JSONArray("[\"$raw\"]").getString(0) }.getOrElse { raw.replace("\\\"", "\"").replace("\\\\", "\\") })
        }
        val text = merged.toString()
        note("play $p: ${flight.findAll(html).count()} potongan flight, ${text.length} B, videoUrls=${text.contains("\"videoUrls\"")}")

        val out = ArrayList<DStream>()
        val arrText = arrayAfter(text, "\"videoUrls\"")
        if (arrText != null) {
            runCatching {
                val arr = JSONArray(arrText)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url")
                    if (u.isNotBlank()) out.add(DStream(u, o.optInt("quality", 0), o.optString("cdn").takeIf { it.isNotBlank() && it != "null" }))
                }
            }.onFailure { note("videoUrls gagal di-parse: ${it.message}") }
        }
        if (out.isEmpty()) { // cadangan: cari URL .m3u8/.mp4 mentah
            val direct = Regex("https?:(?:\\\\?/){2}[^\\s\"'\\\\]+?\\.(?:m3u8|mp4)[^\\s\"'\\\\]*")
            (direct.findAll(text).map { it.value } + direct.findAll(html).map { it.value })
                .map { it.replace("\\/", "/").replace("\\u0026", "&") }.distinct()
                .forEach { out.add(DStream(it, 0, null)) }
        }
        if (out.isEmpty()) {
            diagnose(html, text)
            throw DracinException("Link video nggak ketemu di halaman episode ini")
        }
        return out.distinctBy { it.url }.sortedByDescending { it.quality }
    }

    private var diagDone = false

    /** Dipanggil kalau link video nggak ketemu: catat petunjuk ke log (kata kunci di data halaman + endpoint /api/ di file JS situs) supaya bisa disalin lewat "Salin log". */
    private suspend fun diagnose(html: String, text: String) {
        if (diagDone) return
        diagDone = true
        runCatching {
            for (kw in listOf("videoUrl", "chapterId", "bookId", "episode", "stream", "/api/", "m3u8", "mp4")) {
                val i = text.indexOf(kw, ignoreCase = true)
                if (i >= 0) note("flight '$kw' @$i: " + text.substring((i - 80).coerceAtLeast(0), (i + 200).coerceAtMost(text.length)).replace(Regex("\\s+"), " "))
                else note("flight '$kw': tidak ada")
            }
            val srcs = Regex("/_next/static/[^\"'\\\\ ]+?\\.js").findAll(html).map { it.value }.distinct().toList()
            note("html punya ${srcs.size} file JS")
            val apiRe = Regex("[\"'`](/api/[A-Za-z0-9_\\-/.?=&]{1,80})")
            val apis = LinkedHashSet<String>()
            for (src in srcs.take(40)) {
                val js = runCatching { get(BASE + src, log = false) }.getOrNull() ?: continue
                apiRe.findAll(js).forEach { apis.add(it.groupValues[1]) }
                for (kw in listOf("X-API-Key", "baseURL", "withCredentials", "/api/hlsq")) {
                    var from = 0; var shown = 0
                    while (shown < 4) {
                        val i = js.indexOf(kw, from)
                        if (i < 0) break
                        from = i + kw.length
                        if (js.startsWith("/event", from)) continue
                        note("js ${src.substringAfterLast('/')} '$kw' @$i: " + js.substring((i - 500).coerceAtLeast(0), (i + 700).coerceAtMost(js.length)).replace(Regex("\\s+"), " "))
                        shown++
                    }
                }
            }
            note("endpoint /api/ di JS: " + apis.joinToString(" | ").take(1300))
        }.onFailure { note("diagnose gagal: ${it.message}") }
    }

    /** Ambil array JSON setelah `"key":` dengan pencocokan kurung (aman terhadap kurung di dalam string). */
    private fun arrayAfter(s: String, key: String): String? {
        val k = s.indexOf(key)
        if (k < 0) return null
        val start = s.indexOf('[', k)
        if (start < 0) return null
        var depth = 0; var inStr = false; var esc = false
        for (i in start until s.length) {
            val c = s[i]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
            when (c) { '"' -> inStr = true; '[' -> depth++; ']' -> { depth--; if (depth == 0) return s.substring(start, i + 1) } }
        }
        return null
    }
}
