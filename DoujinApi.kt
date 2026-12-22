package com.lexiaa.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =====================================================================================
//  DOUJIN (18+)  UTAMA: baca langsung HTML situs doujindesu (Jsoup), tanpa key & tanpa kuota.
//  CADANGAN: API situs (/api/manga) lalu API Sylvatica: /api/nsfw/doujin-{search,detail,chapter}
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

    /**
     * DNS-over-HTTPS khusus domain *.desu.* : provider internet di Indonesia sering memblokir domain ini di level DNS
     * (jawabannya IP "Internet Positif" -> HTTP 404 / gambar gagal). DoH lewat IP Cloudflare/Google nggak kena blokir DNS.
     * Kalau DoH gagal, jatuh ke DNS sistem.
     */
    private object DohDns : okhttp3.Dns {
        private val boot = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
        private val memo = ConcurrentHashMap<String, Pair<Long, List<java.net.InetAddress>>>()
        private val servers = listOf("https://1.1.1.1/dns-query", "https://8.8.8.8/resolve", "https://1.0.0.1/dns-query")

        private fun doh(host: String): List<java.net.InetAddress> {
            for (srv in servers) {
                try {
                    val u = srv.toHttpUrl().newBuilder().addQueryParameter("name", host).addQueryParameter("type", "A").build()
                    val body = boot.newCall(Request.Builder().url(u).header("Accept", "application/dns-json").build()).execute().use { r ->
                        if (!r.isSuccessful) null else r.body?.string()
                    } ?: continue
                    val ans = JSONObject(body).optJSONArray("Answer") ?: continue
                    val out = ArrayList<java.net.InetAddress>()
                    for (i in 0 until ans.length()) {
                        val a = ans.optJSONObject(i) ?: continue
                        if (a.optInt("type") == 1) { // A record
                            val ip = a.optString("data")
                            if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(ip)) out.add(java.net.InetAddress.getByName(ip))
                        }
                    }
                    if (out.isNotEmpty()) return out
                } catch (e: Exception) { /* coba server berikutnya */ }
            }
            return emptyList()
        }

        override fun lookup(hostname: String): List<java.net.InetAddress> {
            if (!hostname.contains("desu") && !hostname.contains("dojing") && !hostname.contains("komiktap") && !hostname.contains("komikdewasa") && !hostname.contains("areakomik") && !hostname.contains("gudangkomik")) return okhttp3.Dns.SYSTEM.lookup(hostname)
            val now = System.currentTimeMillis()
            memo[hostname]?.let { (t, l) -> if (now - t < 10 * 60_000L) return l }
            val l = doh(hostname)
            if (l.isNotEmpty()) { memo[hostname] = now to l; return l }
            return okhttp3.Dns.SYSTEM.lookup(hostname)
        }
    }

    /**
     * WebView tersembunyi: browser asli lolos tantangan Cloudflare, lalu fetch() ke API situs dari DALAM halamannya
     * (same-origin, tanpa key & tanpa kuota). Dipakai kalau OkHttp biasa ditolak situs.
     */
    internal object WebApi {
        @Volatile var ctx: Context? = null
        private val views = ConcurrentHashMap<String, WebView>()
        private val readyAt = ConcurrentHashMap<String, Long>()
        private val mutex = Mutex()
        private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()

        private class Bridge {
            @JavascriptInterface fun done(id: String, body: String) { pending.remove(id)?.complete(body) }
        }

        private suspend fun js(v: WebView, code: String): String = suspendCancellableCoroutine { c ->
            v.evaluateJavascript(code) { c.resume(it ?: "") }
        }

        @SuppressLint("SetJavaScriptEnabled")
        private suspend fun ensure(c: Context, origin: String) = withContext(Dispatchers.Main) {
            if (views[origin] != null && System.currentTimeMillis() - (readyAt[origin] ?: 0L) < 20 * 60_000L) return@withContext
            views.remove(origin)?.let { runCatching { it.stopLoading(); it.destroy() } }
            val v = WebView(c)
            views[origin] = v
            v.settings.javaScriptEnabled = true
            v.settings.domStorageEnabled = true
            v.settings.userAgentString = UA
            v.settings.blockNetworkImage = true
            v.addJavascriptInterface(Bridge(), "LexBridge")
            v.webViewClient = WebViewClient()
            v.loadUrl("$origin/")
            delay(1500)
            val start = System.currentTimeMillis()
            while (System.currentTimeMillis() - start < 30_000L) {
                val title = js(v, "document.title").lowercase()
                val blocked = title.contains("just a moment") || title.contains("attention required") || title.contains("sebentar")
                if (!blocked && js(v, "document.readyState").contains("complete")) { readyAt[origin] = System.currentTimeMillis(); return@withContext }
                delay(700)
            }
            views.remove(origin); runCatching { v.destroy() }
            throw IOException("WebView: Cloudflare menahan $origin (atau situs nggak kebuka)")
        }

        /** fetch() dari dalam halaman origin (sudah lolos Cloudflare). Hasilnya teks mentah (JSON / HTML). */
        suspend fun get(origin: String, pathAndQuery: String, headers: Map<String, String> = emptyMap()): String = mutex.withLock {
            val c = ctx ?: throw IOException("WebView belum siap")
            ensure(c, origin)
            val id = java.util.UUID.randomUUID().toString()
            val d = CompletableDeferred<String>()
            pending[id] = d
            val code = "fetch(" + JSONObject.quote(pathAndQuery) + ",{credentials:'include',headers:" + JSONObject(headers).toString() + "})" +
                ".then(function(r){return r.text().then(function(t){LexBridge.done('" + id + "',(r.ok?'OK:':'HTTP'+r.status+':')+t)})})" +
                ".catch(function(e){LexBridge.done('" + id + "','ERR:'+e)})"
            withContext(Dispatchers.Main) { views[origin]?.evaluateJavascript(code, null) }
            val res = withTimeoutOrNull(25_000L) { d.await() }
            if (res == null) { pending.remove(id); readyAt.remove(origin); throw IOException("WebView: timeout") }
            if (!res.startsWith("OK:")) { if (!res.startsWith("HTTP4")) readyAt.remove(origin); throw IOException("WebView ${res.take(60)}") }
            res.substring(3)
        }
    }

    /** Client untuk gambar Coil: sama dengan client Doujin (DoH). */
    val imageClient: OkHttpClient get() = client

    private val client = OkHttpClient.Builder()
        .dns(DohDns)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val gate = Semaphore(3)
    private val cache = ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    internal var dir: File? = null
    /** dipanggil dari UI: cache disk supaya kuota API (±60 request) nggak habis; bertahan setelah aplikasi ditutup */
    /** Saklar: Sylvatica (API berkuota) cuma dipakai kalau true. Diatur dari Pengaturan Manga. Default MATI. */
    @Volatile var allowApi: Boolean = false
    /** jumlah request Sylvatica sejak aplikasi dibuka (buat dipantau di Logcat, tag Doujin) */
    @Volatile var apiCalls: Int = 0
    @Volatile private var coilSet = false
    fun init(ctx: Context) {
        WebApi.ctx = ctx.applicationContext
        if (dir == null) dir = File(ctx.applicationContext.cacheDir, "doujin").apply { mkdirs() }
        if (!coilSet) {
            coilSet = true
            // loader gambar global: hanya domain *.desu.* yang lewat DoH, sisanya DNS biasa (tetap sama seperti sebelumnya)
            runCatching { coil.Coil.setImageLoader(coil.ImageLoader.Builder(ctx.applicationContext).okHttpClient(client).build()) }
        }
    }
    private fun diskFile(ck: String): File? = dir?.let { File(it, ck.hashCode().toUInt().toString(16) + ck.length) }
    private val H6 = 6 * 3_600_000L
    private val H12 = 3 * 3_600_000L // URL gambar bab ditandatangani & kedaluwarsa 24 jam: jangan di-cache lama

    /** header buat gambar bab: CDN-nya (presigned) biasanya nolak User-Agent bawaan / tanpa Referer */
    const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    /** Gambar Doujin = host yang pernah kita baca dari situs (cover/halaman) + pola CDN yang dikenal. */
    fun isImage(url: String): Boolean {
        if (url.contains("X-Amz-Signature")) return true
        val h = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("").lowercase()
        if (h.isBlank()) return false
        return h in imgHosts || h in HOSTS || h.endsWith("desu.pics") || h.endsWith("desu.xxx") || h.endsWith("desu.photos") || h.endsWith("doujindesu.tv") || h.endsWith("dojing.net") || h.endsWith("areakomik.com") || h.endsWith("gudangkomik.top") || h.endsWith("komiktap.info") || h.endsWith("uqni.net") || h.endsWith("komikdewasa.art") || h.contains("warungkomik")
    }
    /** CDN gambar cuma melayani yang datang dari situs aslinya (host yang lagi aktif) */
    fun referer(url: String): String = when {
        url.contains("dojing.net") -> "https://dojing.net/"
        url.contains("komiktap.info") || url.contains("uqni.net") -> "https://komiktap.info/"
        url.contains("areakomik") || url.contains("gudangkomik") -> "https://areakomik.com/"
        url.contains("komikdewasa") || url.contains("warungkomik") -> "https://komikdewasa.art/"
        else -> "https://$host/"
    }
    internal val ratings = ConcurrentHashMap<String, Double>()

    /** Domain situs yang dicoba berurutan. Kalau situsnya pindah domain, tinggal tambah/ganti di sini (redirect juga diikuti otomatis). */
    private val HOSTS = listOf("doujindesu.tv", "doujindesu.xxx", "doujin.desu.xxx")
    @Volatile private var host: String = HOSTS[0]
    private val imgHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Alasan gagal terakhir (ditampilkan di layar "Gagal memuat" biar gampang dilacak) */
    @Volatile var lastError: String = ""

    // ---------------------------------------------------------------- HTTP

    private suspend fun get(path: String, ttl: Long, vararg q: Pair<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val key = BuildConfig.SYLVATICA_API_KEY.trim()
        val ck = "v2|" + path + "|" + q.joinToString("&") { it.first + "=" + it.second }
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
            if (!allowApi) throw IOException("Situs Doujin gagal (${nativeErr?.message}); cadangan Sylvatica MATI (saklar di Pengaturan Manga)")
            if (key.isBlank()) throw IOException("Situs Doujin nggak bisa dibuka (${nativeErr?.message}) dan SYLVATICA_API_KEY kosong")
            apiCalls++
            Log.w(TAG, "SYLVATICA (kuota) #$apiCalls: $path")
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
    @Volatile private var httpSkipUntil = 0L
    @Volatile private var htmlSkipUntil = 0L
    /** jumlah judul per halaman API doujindesu (dipelajari dari halaman pertama) */
    @Volatile private var desuPageSize = 20

    /** Panggil API internal situs (dipakai front-end mereka sendiri). Hasil dibungkus {data: ...} biar bentuknya sama dengan Sylvatica. */
    private suspend fun native(path: String, q: Array<out Pair<String, String>>): JSONObject {
        val m = q.toMap()
        val url = when (path) {
            "doujin-search" -> "$SITE/api/manga".toHttpUrl().newBuilder().apply {
                if (!m["query"].isNullOrBlank()) addQueryParameter("search", m["query"])
                // API sekarang berhalaman (page=N), bukan offset/limit
                addQueryParameter("page", ((m["offset"]?.toIntOrNull() ?: 0) / desuPageSize.coerceAtLeast(1) + 1).toString())
            }.build()
            "doujin-detail" -> "$SITE/api/manga/${java.net.URLEncoder.encode(m["slug"].orEmpty(), "UTF-8")}".toHttpUrl()
            "doujin-chapter" -> "$SITE/api/chapters/${java.net.URLEncoder.encode(m["id"].orEmpty(), "UTF-8")}".toHttpUrl()
            else -> throw IOException("endpoint tak dikenal")
        }
        val viaHttp: String? = if (System.currentTimeMillis() < httpSkipUntil) null else try {
            gate.withPermit {
                client.newCall(
                    Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", UA)
                        .header("Referer", "$SITE/").header("Origin", SITE).header("X-App-Secret", DesuCrypt.SECRET).build()
                ).execute().use { r ->
                    DesuCrypt.sync(r.header("Date"))
                    if (!r.isSuccessful) throw IOException("Situs Doujin HTTP ${r.code}")
                    r.body?.string().orEmpty()
                }
            }.let { DesuCrypt.maybeDecrypt(it.trim().removePrefix("\uFEFF")) }.trim().removePrefix("\uFEFF").takeIf { it.startsWith("[") || it.startsWith("{") } ?: throw IOException("Situs Doujin balas bukan JSON")
        } catch (e: java.util.concurrent.CancellationException) { throw e }
        catch (e: Exception) {
            httpSkipUntil = System.currentTimeMillis() + 10 * 60_000L // OkHttp ditolak (Cloudflare?): 10 menit ke depan langsung WebView
            Log.w(TAG, "OkHttp ditolak: ${e.message}")
            null
        }
        val body = viaHttp ?: try {
            WebApi.get(SITE, url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: ""), mapOf("X-App-Secret" to DesuCrypt.SECRET)).let { DesuCrypt.maybeDecrypt(it.trim().removePrefix("\uFEFF")) }.trim().removePrefix("\uFEFF")
                .takeIf { it.startsWith("[") || it.startsWith("{") } ?: throw IOException("WebView: respons bukan JSON")
        } catch (e: java.util.concurrent.CancellationException) { throw e }
        catch (e: Exception) { throw IOException("OkHttp & WebView gagal: ${e.message}") }
        // bentuk respons dibaca longgar: array langsung, atau dibungkus {data|manga|results|items: [...]}
        val root: Any = if (body.startsWith("[")) JSONArray(body) else JSONObject(body)
        var data: Any = root
        if (root is JSONObject) {
            for (k in listOf("data", "manga", "results", "items")) {
                val v = root.opt(k)
                if ((v is JSONArray || v is JSONObject) && (path == "doujin-search" || root.optString("slug").isBlank())) { data = v; break }
            }
        }
        // validasi: respons "sukses" tapi kosong / salah bentuk = anggap gagal supaya jatuh ke cadangan (dan nggak ke-cache)
        when (path) {
            "doujin-search" -> {
                val arr = data as? JSONArray ?: throw IOException("Situs Doujin: bentuk daftar tak dikenal")
                var ok = false
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { if (s(it, "slug").isNotBlank() && s(it, "title").isNotBlank()) ok = true }
                if (!ok) throw IOException("Situs Doujin: daftar kosong")
                if ((m["offset"]?.toIntOrNull() ?: 0) == 0 && arr.length() > 5) desuPageSize = arr.length()
            }
            "doujin-detail" -> if ((data as? JSONObject)?.let { s(it, "title").isNotBlank() } != true) throw IOException("Situs Doujin: detail kosong")
            "doujin-chapter" -> if (((data as? JSONObject)?.optJSONArray("content_urls")?.length() ?: 0) == 0) throw IOException("Situs Doujin: bab tanpa gambar")
        }
        val out = JSONObject().put("data", data)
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

    private suspend fun legacyHome(): List<Manga> = browseRaw(null, 0, 40).sortedByDescending { it.updated }.map { it.manga }

    private suspend fun legacyLatest(want: Int): List<LatestItem> =
        browseRaw(null, 0, 40).sortedByDescending { it.updated }
            .mapNotNull { h -> h.last?.let { LatestItem(h.manga, it) } }.take(want)

    /** Beranda/jelajah = semua judul; cari/genre = kata kunci. Pagination pakai offset API. */
    private suspend fun legacyList(q: MQuery, offset: Int): MPage {
        val term = q.title?.takeIf { it.isNotBlank() } ?: q.genre?.takeIf { it.isNotBlank() }
        val hits = browseRaw(term, offset, PAGE)
        val items = hits.map { it.manga }
        return if (hits.isEmpty() || hits.size < minOf(PAGE, desuPageSize)) MPage(items, offset + items.size) else MPage(items, offset + items.size + 1)
    }

    private suspend fun legacyDetail(m: Manga): Manga {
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


    /** Urut dari bab paling lama (UI yang membaliknya) */
    private suspend fun legacyChapters(m: Manga, onPartial: (List<MChapter>) -> Unit): List<MChapter> {
        val arr = get("doujin-detail", H6, "slug" to m.id.removePrefix(PREFIX)).optJSONObject("data")?.optJSONArray("chapters")
            ?: return emptyList()
        val out = ArrayList<MChapter>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.takeIf { it.optBoolean("is_honeypot", false).not() }?.let { c -> toChapter(c, m.id)?.let { out.add(it) } }
        val sorted = if (out.all { it.num != null }) out.sortedBy { it.num?.toFloatOrNull() ?: -1f } else out.asReversed()
        onPartial(sorted)
        return sorted
    }

    private suspend fun legacyPages(c: MChapter): List<String> {
        val arr = get("doujin-chapter", H12, "id" to c.id.removePrefix(PREFIX)).optJSONObject("data")?.optJSONArray("content_urls")
            ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.startsWith("http") }?.let { out.add(it) }
        return out
    }

    // =================================================================================
    //  JALUR UTAMA: HTML situs doujindesu
    // =================================================================================

    private class Page(val body: String, val url: String)
    private val htmlCache = ConcurrentHashMap<String, Pair<Long, Page>>()
    private val H1 = 3_600_000L
    private val slugRe = Regex("^/manga/([^/?#]+)/?$")
    private val chapterRe = Regex("chapter", RegexOption.IGNORE_CASE)
    private val numRe = Regex("chapter[-_ ]*(\\d+(?:[.-]\\d+)?)", RegexOption.IGNORE_CASE)
    @Volatile private var siteSize = 20

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
    private fun pathOf(u: String): String = runCatching { java.net.URI(u).path.orEmpty() }.getOrDefault("")

    /** Ambil halaman HTML. Coba host aktif dulu, lalu host lain. Host akhir (setelah redirect) diingat buat Referer gambar. */
    private suspend fun fetch(path: String, ttl: Long, form: Map<String, String>? = null, ref: String? = null): Page = withContext(Dispatchers.IO) {
        val ck = "h|$path|" + (form?.entries?.joinToString("&") { it.key + "=" + it.value } ?: "")
        val now = System.currentTimeMillis()
        if (ttl > 0) htmlCache[ck]?.let { (t, p) -> if (now - t < ttl) return@withContext p }
        val df = diskFile(ck)
        if (ttl > 0 && df != null && df.exists() && now - df.lastModified() < ttl) {
            runCatching { df.readText() }.getOrNull()?.let { raw ->
                val nl = raw.indexOf('\n')
                if (nl > 0) { val p = Page(raw.substring(nl + 1), raw.substring(0, nl)); htmlCache[ck] = df.lastModified() to p; return@withContext p }
            }
        }
        val errs = ArrayList<String>()
        for (h in listOf(host) + HOSTS.filter { it != host }) {
            try {
                val page = gate.withPermit {
                    val rb = Request.Builder().url("https://$h$path")
                        .header("User-Agent", UA)
                        .header("Referer", ref ?: "https://$h/")
                        .header("Accept-Language", "id-ID,id;q=0.9,en;q=0.5")
                    if (form != null) {
                        val fb = FormBody.Builder(); form.forEach { fb.add(it.key, it.value) }
                        rb.post(fb.build()).header("X-Requested-With", "XMLHttpRequest")
                    } else rb.header("Accept", "text/html,application/xhtml+xml,*/*")
                    client.newCall(rb.build()).execute().use { r ->
                        val s = r.body?.string().orEmpty()
                        val cf = (r.code == 403 || r.code == 503) && (s.contains("Just a moment", true) || s.contains("cf-browser-verification", true))
                        if (cf) throw IOException("diblokir Cloudflare (HTTP ${r.code})")
                        if (!r.isSuccessful) throw IOException("HTTP ${r.code} $path")
                        if (s.isBlank()) throw IOException("respons kosong")
                        Page(s, r.request.url.toString())
                    }
                }
                host = java.net.URI(page.url).host?.takeIf { it.isNotBlank() } ?: h
                if (ttl > 0) { htmlCache[ck] = now to page; runCatching { df?.writeText(page.url + "\n" + page.body) } }
                return@withContext page
            } catch (e: java.util.concurrent.CancellationException) { throw e }
            catch (e: Exception) { errs.add("$h: ${e.message ?: e.javaClass.simpleName}") }
        }
        throw IOException(errs.joinToString(" | "))
    }

    private fun resolve(base: String, rel: String): String? =
        runCatching { java.net.URL(java.net.URL(base), rel.trim()).toString() }.getOrNull()

    /** URL gambar dari <img>: utamakan atribut lazy-load (src sering cuma placeholder). Hasilnya selalu absolut. */
    private fun imgUrl(el: Element?, base: String): String? {
        if (el == null) return null
        val cands = ArrayList<String>()
        for (a in listOf("data-src", "data-lazy-src", "data-original", "data-cfsrc", "data-lazy", "src")) cands.add(el.attr(a))
        el.attr("srcset").ifBlank { el.attr("data-srcset") }.split(",").firstOrNull()?.trim()?.split(" ")?.firstOrNull()?.let { cands.add(it) }
        for (c in cands) {
            val t = c.trim()
            if (t.isBlank() || t.startsWith("data:") || t.contains("placeholder", true) || t.contains("blank.gif", true) || t.contains("loading.", true)) continue
            val u = resolve(base, t) ?: continue
            if (!u.startsWith("http")) continue
            runCatching { java.net.URI(u).host?.lowercase() }.getOrNull()?.let { imgHosts.add(it) }
            return u
        }
        return null
    }

    private fun slugOf(a: Element): String? = slugRe.find(pathOf(a.absUrl("href")))?.groupValues?.get(1)?.takeIf { it != "page" }

    private class Card(val manga: Manga, val chHref: String?)

    /** Cari semua kartu judul di halaman daftar tanpa bergantung pada nama class tema: tautan /manga/<slug>/ yang berisi gambar. */
    private fun parseCards(doc: Document, base: String): List<Card> {
        val anchors = LinkedHashMap<String, Element>()
        for (a in doc.select("a[href]")) {
            val slug = slugOf(a) ?: continue
            if (a.selectFirst("img") == null) continue
            anchors.putIfAbsent(slug, a)
        }
        val out = ArrayList<Card>()
        for ((slug, a) in anchors) {
            var card: Element = a
            for (i in 0 until 4) {
                val p = card.parent() ?: break
                if (p.tagName() == "body" || p.tagName() == "html") break
                val slugs = p.select("a[href]").mapNotNull { slugOf(it) }.toSet()
                if (slugs.size <= 1) card = p else break
            }
            val img = a.selectFirst("img")
            val title = listOf(
                a.attr("title"), img?.attr("alt").orEmpty(),
                card.selectFirst("h1,h2,h3,h4,.title,.tt,.name")?.text().orEmpty(), a.text()
            ).map { it.trim() }.firstOrNull { it.isNotBlank() } ?: continue
            val cover = imgUrl(img, base)
            card.selectFirst(".score, .rating, .numscore, .rt")?.text()?.trim()?.replace(',', '.')?.toDoubleOrNull()?.let { ratings[PREFIX + slug] = it }
            val chHref = card.select("a[href]").map { it.absUrl("href") }
                .firstOrNull { slugRe.find(pathOf(it)) == null && chapterRe.containsMatchIn(pathOf(it)) }
            out.add(Card(Manga(id = PREFIX + slug, title = title, cover = cover, origLang = "ja", sourceId = SRC), chHref))
        }
        return out
    }

    private fun chapterOf(path: String, text: String = "", mangaId: String): MChapter {
        val p = path.trim('/')
        val num = numRe.find(p)?.groupValues?.get(1)?.replace('-', '.') ?: numRe.find(text)?.groupValues?.get(1)?.replace(',', '.')
        return MChapter(id = PREFIX + p, num = num, vol = null, title = "", lang = "id", group = "Doujin", pages = 0, publishAt = "", mangaId = mangaId)
    }

    private fun listPath(term: String?, page: Int): String {
        val pg = if (page > 1) "page/$page/" else ""
        val q = if (term.isNullOrBlank()) "order=update" else "title=${enc(term)}&order=update"
        return "/manga/$pg?$q"
    }

    private class HtmlList(val cards: List<Card>, val hasNext: Boolean)

    private suspend fun htmlList(term: String?, page: Int): HtmlList {
        val p = try { fetch(listPath(term, page), H1) } catch (e: IOException) {
            if (term.isNullOrBlank() && page == 1) fetch("/", H1) else throw e // path /manga/ salah -> coba halaman depan
        }
        val doc = Jsoup.parse(p.body, p.url)
        val cards = parseCards(doc, p.url)
        if (cards.isEmpty()) {
            val noHit = Regex("tidak ditemukan|tidak ada hasil|not found|no results|nothing found", RegexOption.IGNORE_CASE).containsMatchIn(doc.text())
            if (page > 1 || (!term.isNullOrBlank() && noHit)) return HtmlList(emptyList(), false) // memang nggak ada hasil
            throw IOException("halaman kebuka tapi daftar judul nggak terbaca (judul halaman: \"${doc.title().take(50)}\")")
        }
        if (page == 1) siteSize = cards.size.coerceAtLeast(1)
        val next = doc.selectFirst("a.next, a[rel=next], .next.page-numbers, .pagination .next, .hpage a.r") != null
        return HtmlList(cards, next)
    }

    private suspend fun <T> withFallback(html: suspend () -> T, legacy: suspend () -> T): T {
        try {
            if (System.currentTimeMillis() < htmlSkipUntil) throw IOException("lewati HTML (gagal barusan)")
            val r = html(); lastError = ""; return r
        } catch (e: java.util.concurrent.CancellationException) { throw e }
        catch (e: Exception) {
            lastError = (e.message ?: e.javaClass.simpleName).take(220)
            if (!lastError.startsWith("lewati")) htmlSkipUntil = System.currentTimeMillis() + 15 * 60_000L // situs sekarang SPA: jangan buang waktu tiap request
            Log.w(TAG, "HTML gagal: $lastError")
            try { return legacy() } catch (e2: java.util.concurrent.CancellationException) { throw e2 }
            catch (e2: Exception) {
                lastError = (lastError + " || cadangan: " + (e2.message ?: e2.javaClass.simpleName)).take(400)
                throw IOException(lastError)
            }
        }
    }

    // ---------------------------------------------------------------- yang dipakai MangaHub

    private suspend fun homeDesu(): List<Manga> = withFallback({
        val a = htmlList(null, 1)
        val b = if (a.hasNext || a.cards.size >= 10) runCatching { htmlList(null, 2).cards }.getOrDefault(emptyList()) else emptyList()
        (a.cards + b).map { it.manga }.distinctBy { it.id }
    }, { legacyHome() })

    private suspend fun latestDesu(want: Int): List<LatestItem> = withFallback({
        htmlList(null, 1).cards.mapNotNull { c ->
            val href = c.chHref ?: return@mapNotNull null
            LatestItem(c.manga, chapterOf(pathOf(href), mangaId = c.manga.id))
        }.take(want)
    }, { legacyLatest(want) })

    /** Beranda/jelajah = semua judul; cari/genre = kata kunci. Halaman situs dihitung dari offset. */
    private suspend fun listDesu(q: MQuery, offset: Int): MPage {
        val term = q.title?.takeIf { it.isNotBlank() } ?: q.genre?.takeIf { it.isNotBlank() }
        return withFallback({
            val page = offset / siteSize.coerceAtLeast(1) + 1
            val r = htmlList(term, page)
            val items = r.cards.map { it.manga }
            MPage(items, if (r.hasNext || items.size >= siteSize) offset + items.size + 1 else offset + items.size)
        }, { legacyList(q, offset) })
    }

    /** Satu halaman doujindesu (dipakai Jelajahi). */
    suspend fun desuPage(page: Int): MsListing = withFallback({
        val r = htmlList(null, page)
        MsListing(r.cards.map { it.manga }, r.hasNext)
    }, {
        val r = legacyList(MQuery(), (page - 1) * desuPageSize)
        MsListing(r.items, r.total > (page - 1) * desuPageSize + r.items.size)
    })

    private fun isHtmlId(id: String) = chapterRe.containsMatchIn(id)

    private suspend fun detailDesu(m: Manga): Manga = withFallback({
        val slug = m.id.removePrefix(PREFIX)
        val p = fetch("/manga/$slug/", H6)
        val d = Jsoup.parse(p.body, p.url)
        val title = d.selectFirst("h1")?.text()?.trim().orEmpty()
        val cover = imgUrl(d.selectFirst(".thumb img, .thumbnail img, figure img, .entry-content img"), p.url)
            ?: d.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() }?.let { resolve(p.url, it) }?.also { u -> runCatching { java.net.URI(u).host?.lowercase() }.getOrNull()?.let { imgHosts.add(it) } }
        val desc = d.selectFirst(".pdesc, .desc, .entry-content p, .synopsis")?.text()?.trim().orEmpty()
            .ifBlank { d.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty() }
        val tags = d.select("a[href*=\"/genre/\"], a[href*=\"/genres/\"]").map { it.text().trim() }.filter { it.isNotBlank() }.distinct().take(10)
        val status = Regex("(Publishing|Finished|Ongoing|Completed|Tamat)", RegexOption.IGNORE_CASE).find(d.text())?.value.orEmpty()
        m.copy(
            title = title.ifBlank { m.title }, cover = cover ?: m.cover, desc = desc.ifBlank { m.desc },
            tags = tags.ifEmpty { m.tags }, status = status.replaceFirstChar { it.uppercase() }.ifBlank { m.status }
        )
    }, { legacyDetail(m) })

    fun rating(m: Manga): Double? = ratings[m.id]?.takeIf { it > 0 }

    /** Urut dari bab paling lama (UI yang membaliknya) */
    private suspend fun chaptersDesu(m: Manga, onPartial: (List<MChapter>) -> Unit): List<MChapter> = withFallback({
        val slug = m.id.removePrefix(PREFIX)
        val p = fetch("/manga/$slug/", H6)
        val d = Jsoup.parse(p.body, p.url)
        val scope = d.selectFirst("#chapter_list, #chapterlist, .chapter_list, .chapterlist, .eplister, .chlist, .epsleft")
        var anchors = (scope?.select("a[href]") ?: d.select("a[href]")).filter { a ->
            val path = pathOf(a.absUrl("href"))
            slugRe.find(path) == null && chapterRe.containsMatchIn(path) && path.trim('/').isNotEmpty()
        }
        if (scope == null) anchors.filter { pathOf(it.absUrl("href")).trim('/').startsWith(slug) }.let { if (it.isNotEmpty()) anchors = it }
        val out = LinkedHashMap<String, MChapter>()
        for (a in anchors) { val c = chapterOf(pathOf(a.absUrl("href")), a.text(), m.id); out.putIfAbsent(c.id, c) }
        if (out.isEmpty()) throw IOException("daftar bab nggak ketemu di halaman judul")
        val l = out.values.toList()
        val sorted = if (l.all { it.num != null }) l.sortedBy { it.num?.toFloatOrNull() ?: -1f } else l.asReversed()
        onPartial(sorted)
        sorted
    }, { legacyChapters(m, onPartial) })

    private val badImg = Regex("logo|banner|avatar|gravatar|favicon|emoji|/themes/|/ads?/", RegexOption.IGNORE_CASE)

    private fun readerImages(doc: Document, base: String): List<String> {
        var els = doc.select("#anu img, #reader img, .reader-area img, #chapter_body img, .chapter-content img, .entry-content img, .main img")
        val fromScope = els.isNotEmpty()
        if (!fromScope) els = doc.select("img")
        var urls = els.mapNotNull { imgUrl(it, base) }.filter { !badImg.containsMatchIn(it) }.distinct()
        if (!fromScope && urls.isNotEmpty()) { // tanpa wadah pembaca: ambil gambar dari CDN yang paling banyak (itu halaman bab, bukan thumbnail lain)
            val top = urls.groupBy { runCatching { java.net.URI(it).host }.getOrNull() }.maxByOrNull { it.value.size }?.value
            if (top != null) urls = top
        }
        return urls
    }

    private suspend fun pagesDesu(c: MChapter): List<String> {
        val id = c.id.removePrefix(PREFIX)
        if (!isHtmlId(id)) return legacyPages(c)
        return withFallback({
            val p = fetch("/$id/", 10 * 60_000L)
            val doc = Jsoup.parse(p.body, p.url)
            var imgs = readerImages(doc, p.url)
            if (imgs.isEmpty()) { // situs memuat gambar lewat ajax: POST id bab ke ch.php
                val rid = doc.selectFirst("#reader[data-id], #anu[data-id], .reader[data-id], [id=reader] [data-id], [data-id]")?.attr("data-id").orEmpty()
                if (rid.isNotBlank()) {
                    val r = fetch("/themes/ajax/ch.php", 0, form = mapOf("id" to rid), ref = p.url)
                    imgs = readerImages(Jsoup.parse(r.body, r.url), r.url)
                }
            }
            if (imgs.isEmpty()) throw IOException("gambar bab nggak ketemu (judul halaman: \"${doc.title().take(50)}\")")
            imgs
        }, { legacyPages(c) })
    }

    // ---------------------------------------------------------------- fasad: doujindesu + Dojing (saklar useDojing)

    /** Saklar sumber tambahan. Diatur dari Pengaturan Manga. Default NYALA. */
    @Volatile var useDojing: Boolean = true
    @Volatile var useKomiktap: Boolean = true
    @Volatile var useKomdew: Boolean = true
    @Volatile var useArea: Boolean = true
    /** filter tipe ala areakomik: "" = semua; manga|manhwa|manhua|lokal|toon = hanya AreaKomik dengan tipe itu */
    @Volatile var typeFilter: String = ""

    /** Kunci ke satu sumber (dari sidebar): "" = semua; desu|dojing|komiktap|komdew|area. Nggak disimpan. */
    @Volatile var only: String = ""
    var lockType by androidx.compose.runtime.mutableStateOf("")
    var lockGenre by androidx.compose.runtime.mutableStateOf("")
    private val filtering: Boolean get() = only.isNotEmpty() && (lockType.isNotEmpty() || lockGenre.isNotEmpty())
    private suspend fun filtered(page: Int): MsListing = when {
        only == "dojing" -> Dojing.filtered(lockType, lockGenre, page)
        only == "komiktap" -> Komiktap.filtered(lockType, lockGenre, page)
        only == "area" && lockGenre.isEmpty() -> AreaKomikSite.listTyped(null, page, lockType)
        only == "area" -> AreaKomikSite.listTyped(lockGenre, page, "")
        only == "komdew" -> Komikdewasa.list(lockGenre, page)
        else -> { // doujindesu: genre dicari sebagai kata kunci
            val r = listDesu(MQuery(title = lockGenre), (page - 1) * siteSize.coerceAtLeast(1))
            MsListing(r.items, r.total > (page - 1) * siteSize + r.items.size)
        }
    }
    private fun onlySite(): MsSite? = when (only) { "dojing" -> Dojing; "komiktap" -> Komiktap; "komdew" -> Komikdewasa; "area" -> AreaKomikSite; else -> null }

    private fun sites(): List<MsSite> = listOfNotNull(Dojing.takeIf { useDojing }, Komiktap.takeIf { useKomiktap }, Komikdewasa.takeIf { useKomdew }, AreaKomikSite.takeIf { useArea })
    private fun siteOf(id: String): MsSite? = listOf(Dojing, Komiktap, Komikdewasa, AreaKomikSite).firstOrNull { it.isId(id.removePrefix(PREFIX)) }

    private fun <T> interleave(lists: List<List<T>>): List<T> {
        val out = ArrayList<T>(lists.sumOf { it.size })
        var i = 0
        while (lists.any { i < it.size }) { lists.forEach { if (i < it.size) out.add(it[i]) }; i++ }
        return out
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> =
        try { Result.success(block()) } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "sumber gagal: ${e.message}"); Result.failure(e) }

    private fun <T> allFailed(rs: List<Result<T>>): Boolean = rs.all { it.isFailure }

    suspend fun home(): List<Manga> {
        if (filtering) return filtered(1).items
        onlySite()?.let { return it.list(null, 1).items }
        if (only == "desu") return homeDesu()
        if (typeFilter.isNotBlank()) return AreaKomikSite.listTyped(null, 1, typeFilter).items
        val ss = sites()
        if (ss.isEmpty()) return homeDesu()
        val rs = listOf(attempt { homeDesu() }) + ss.map { s -> attempt { s.list(null, 1).items } }
        if (allFailed(rs)) throw (rs.first().exceptionOrNull() ?: IOException("Doujin gagal"))
        if (rs.first().isSuccess) lastError = ""
        return interleave(rs.map { it.getOrNull().orEmpty() }).distinctBy { it.id }
    }

    suspend fun latest(want: Int): List<LatestItem> {
        if (filtering) return emptyList()
        onlySite()?.let { return it.latest().take(want) }
        if (only == "desu") return latestDesu(want)
        if (typeFilter.isNotBlank()) return AreaKomikSite.latestTyped(typeFilter).take(want)
        val ss = sites()
        if (ss.isEmpty()) return latestDesu(want)
        val rs = listOf(attempt { latestDesu(want) }) + ss.map { s -> attempt { s.latest() } }
        if (allFailed(rs)) throw (rs.first().exceptionOrNull() ?: IOException("Doujin gagal"))
        return interleave(rs.map { it.getOrNull().orEmpty() }).distinctBy { it.manga.id }.take(want)
    }

    suspend fun list(q: MQuery, offset: Int): MPage {
        if (filtering && q.title.isNullOrBlank()) {
            val r = filtered(offset / 20 + 1)
            return MPage(r.items, offset + r.items.size + if (r.hasNext) 1 else 0)
        }
        onlySite()?.let { s ->
            val term = q.title?.takeIf { it.isNotBlank() } ?: q.genre?.takeIf { it.isNotBlank() }
            val r = s.list(term, offset / s.pageSize.coerceAtLeast(1) + 1)
            return MPage(r.items, offset + r.items.size + if (r.hasNext) 1 else 0)
        }
        if (only == "desu") return listDesu(q, offset)
        if (typeFilter.isNotBlank()) {
            val t = q.title?.takeIf { it.isNotBlank() }
            val page = offset / AreaKomikSite.pageSize.coerceAtLeast(1) + 1
            val r = AreaKomikSite.listTyped(t, page, typeFilter)
            return MPage(r.items, offset + r.items.size + if (r.hasNext) 1 else 0)
        }
        val ss = sites()
        if (ss.isEmpty()) return listDesu(q, offset)
        val term = q.title?.takeIf { it.isNotBlank() } ?: q.genre?.takeIf { it.isNotBlank() }
        val per = siteSize.coerceAtLeast(1)
        val page = offset / (per + ss.sumOf { it.pageSize.coerceAtLeast(1) }) + 1
        val a = attempt { listDesu(q, (page - 1) * per) }
        val bs = ss.map { s -> attempt { s.list(term, page) } }
        if (a.isFailure && allFailed(bs)) throw (a.exceptionOrNull() ?: IOException("Doujin gagal"))
        val aNext = a.getOrNull()?.let { it.total > (page - 1) * per + it.items.size } == true
        val bNext = bs.any { it.getOrNull()?.hasNext == true }
        val items = interleave(listOf(a.getOrNull()?.items.orEmpty()) + bs.map { it.getOrNull()?.items.orEmpty() }).distinctBy { it.id }
        return MPage(items, offset + items.size + if (aNext || bNext) 1 else 0)
    }

    suspend fun detail(m: Manga): Manga = siteOf(m.id)?.detail(m) ?: detailDesu(m)

    suspend fun chapters(m: Manga, onPartial: (List<MChapter>) -> Unit): List<MChapter> =
        siteOf(m.id)?.let { s -> s.chapters(m).also { onPartial(it) } } ?: chaptersDesu(m, onPartial)

    suspend fun pages(c: MChapter): List<String> = siteOf(c.id)?.pages(c) ?: pagesDesu(c)
}
