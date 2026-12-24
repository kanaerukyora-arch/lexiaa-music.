package com.lexiaa.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =====================================================================================
//  MODEL
// =====================================================================================

data class Manga(
    val id: String,
    val title: String,
    val cover: String?,          // URL cover (ukuran sedang)
    val desc: String = "",
    val author: String = "",
    val tags: List<String> = emptyList(),
    val status: String = "",
    val year: Int? = null,
    val origLang: String = "",
    val sourceId: String = "mangadex",
    val alts: List<String> = emptyList()   // judul alternatif, dipakai buat nyocokin ke Komiku
) {
    /** Manga / Manhwa / Manhua dari bahasa aslinya */
    val kind: String get() = when (origLang) {
        "ja" -> "Manga"
        "ko" -> "Manhwa"
        "zh", "zh-hk" -> "Manhua"
        else -> ""
    }
}

data class MChapter(
    val id: String,
    val num: String?,            // nomor bab, null = oneshot
    val vol: String?,
    val title: String,
    val lang: String,
    val group: String,
    val pages: Int,
    val publishAt: String,
    val mangaId: String = ""
) {
    /** "mangadex" atau "komiku" (bab Komiku id-nya berawalan "kmk:") */
    val source: String get() = when {
        id.startsWith(Komiku.PREFIX) -> Komiku.SRC
        id.startsWith(Webtoon.PREFIX) -> Webtoon.SRC
        id.startsWith(Doujin.PREFIX) -> Doujin.SRC
        else -> "mangadex"
    }
    val label: String get() = if (num != null) "Ch. $num" else "Oneshot"
}

data class LatestItem(val manga: Manga, val chapter: MChapter)

data class MPage(val items: List<Manga>, val total: Int)

/** Satu permintaan daftar manga (dipakai Beranda, "Lihat semua", Cari, dan genre) */
data class MQuery(
    val title: String? = null,
    val tagId: String? = null,
    val genre: String? = null,          // slug genre Komiku (dipakai kalau sumbernya Komiku)
    val order: String = "followedCount",
    val origLang: List<String> = emptyList(),
    val createdSince: String? = null,
    val heading: String = ""
)

/** Jenis bacaan di Beranda manga */
class MKind(val label: String, val langs: List<String>)

val MKinds = listOf(
    MKind("Semua", emptyList()),
    MKind("Manga", listOf("ja")),
    MKind("Manhwa", listOf("ko")),
    MKind("Manhua", listOf("zh", "zh-hk")),
    MKind("Webtoon", Webtoon.LANGS),
    MKind("Doujin", Doujin.LANGS) // 18+: di belakang gerbang umur (MangaStore.adultOk)
)

/** Bahasa bacaan: kode MangaDex -> nama */
class MLang(val code: String, val name: String)

val MLangs = listOf(
    MLang("id", "Bahasa Indonesia"),
    MLang("en", "English"),
    MLang("es-la", "Español (LATAM)"),
    MLang("es", "Español (España)"),
    MLang("pt-br", "Português (Brasil)"),
    MLang("fr", "Français"),
    MLang("ru", "Русский"),
    MLang("vi", "Tiếng Việt"),
    MLang("tr", "Türkçe"),
    MLang("it", "Italiano"),
    MLang("de", "Deutsch"),
    MLang("ar", "العربية"),
    MLang("th", "ไทย")
)

// =====================================================================================
//  API MANGADEX  (resmi, gratis, tanpa login: https://api.mangadex.org/docs)
// =====================================================================================

object MangaDex {
    private const val BASE = "https://api.mangadex.org"
    private const val COVERS = "https://uploads.mangadex.org/covers"
    private const val MUA = "LexiaaMusic/1.8 (Android; manga reader)"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // MangaDex membatasi sekitar 5 permintaan/detik: maksimal 3 jalan bareng
    private val gate = Semaphore(3)
    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()
    private const val TTL = 5 * 60_000L

    private val RATINGS = listOf("safe", "suggestive")

    private fun enc(q: List<Pair<String, String>>): String = buildString {
        q.forEach { (k, v) ->
            if (isNotEmpty()) append('&')
            append(java.net.URLEncoder.encode(k, "UTF-8")).append('=').append(java.net.URLEncoder.encode(v, "UTF-8"))
        }
    }

    /** GET JSON. Otomatis ulang sekali kalau kena batas (429). Blocking-safe: jalan di Dispatchers.IO. */
    private suspend fun get(path: String, q: List<Pair<String, String>> = emptyList(), cached: Boolean = true): JSONObject =
        withContext(Dispatchers.IO) {
            val url = BASE + path + if (q.isEmpty()) "" else "?" + enc(q)
            val now = System.currentTimeMillis()
            if (cached) cache[url]?.let { (t, body) -> if (now - t < TTL) return@withContext JSONObject(body) }
            var attempt = 0
            var out: JSONObject? = null
            while (out == null) {
                val res = gate.withPermit {
                    client.newCall(Request.Builder().url(url.toHttpUrl()).header("User-Agent", MUA).build()).execute().use { r ->
                        val body = r.body?.string().orEmpty()
                        Triple(r.code, body, r.header("X-RateLimit-Retry-After"))
                    }
                }
                val (code, body, retry) = res
                if (code == 429 && attempt < 2) {
                    attempt++
                    val wait = retry?.toLongOrNull()?.let { (it * 1000 - System.currentTimeMillis()).coerceIn(500, 4000) } ?: 1200L
                    delay(wait)
                    continue
                }
                if (code !in 200..299) throw java.io.IOException("MangaDex HTTP $code")
                if (cached) cache[url] = now to body
                out = JSONObject(body)
            }
            out!!
        }

    // ---------------------------------------------------------------- parsing

    private fun pick(o: JSONObject?, vararg prefer: String): String {
        if (o == null || o.length() == 0) return ""
        for (k in prefer) { val v = o.optString(k, ""); if (v.isNotBlank()) return v }
        val ks = o.keys()
        while (ks.hasNext()) { val v = o.optString(ks.next(), ""); if (v.isNotBlank()) return v }
        return ""
    }

    private fun parseManga(o: JSONObject): Manga {
        val a = o.getJSONObject("attributes")
        val id = o.getString("id")
        var title = pick(a.optJSONObject("title"), "en", "ja-ro", "ko-ro", "zh-ro")
        if (title.isBlank()) {
            val alts = a.optJSONArray("altTitles")
            if (alts != null && alts.length() > 0) title = pick(alts.optJSONObject(0), "en", "ja-ro")
        }
        val desc = pick(a.optJSONObject("description"), Lang.code, "en")
        var cover: String? = null
        var author = ""
        val rels = o.optJSONArray("relationships") ?: JSONArray()
        for (i in 0 until rels.length()) {
            val r = rels.getJSONObject(i)
            val at = r.optJSONObject("attributes") ?: continue
            when (r.optString("type")) {
                "cover_art" -> at.optString("fileName").takeIf { it.isNotBlank() }?.let { cover = "$COVERS/$id/$it.512.jpg" }
                "author" -> if (author.isBlank()) author = at.optString("name")
            }
        }
        val tagsArr = a.optJSONArray("tags") ?: JSONArray()
        val genres = ArrayList<String>()
        val others = ArrayList<String>()
        for (i in 0 until tagsArr.length()) {
            val t = tagsArr.getJSONObject(i).optJSONObject("attributes") ?: continue
            val n = pick(t.optJSONObject("name"), "en")
            if (n.isBlank()) continue
            if (t.optString("group") == "genre") genres.add(n) else others.add(n)
        }
        val alts = ArrayList<String>()
        a.optJSONArray("altTitles")?.let { arr ->
            for (i in 0 until minOf(arr.length(), 16)) {
                val o = arr.optJSONObject(i) ?: continue
                listOf("id", "en", "ja-ro", "ko-ro", "zh-ro").forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { alts.add(it) } }
            }
        }
        a.optJSONObject("title")?.let { t -> t.keys().forEach { k -> t.optString(k).takeIf { it.isNotBlank() && it != title }?.let { alts.add(it) } } }
        return Manga(
            id = id, title = title.ifBlank { "Tanpa judul" }, cover = cover, desc = desc.trim(),
            author = author, tags = genres + others,
            status = a.optString("status"),
            year = if (a.isNull("year")) null else a.optInt("year").takeIf { it > 0 },
            origLang = a.optString("originalLanguage"),
            alts = alts.distinct().take(8)
        )
    }

    private fun parseChapter(o: JSONObject, mangaIdHint: String = ""): MChapter {
        val a = o.getJSONObject("attributes")
        var group = ""
        var mid = mangaIdHint
        val rels = o.optJSONArray("relationships") ?: JSONArray()
        for (i in 0 until rels.length()) {
            val r = rels.getJSONObject(i)
            when (r.optString("type")) {
                "scanlation_group" -> if (group.isBlank()) group = r.optJSONObject("attributes")?.optString("name").orEmpty()
                "manga" -> if (mid.isBlank()) mid = r.optString("id")
            }
        }
        fun s(k: String): String? = if (a.isNull(k)) null else a.optString(k).takeIf { it.isNotBlank() }
        return MChapter(
            id = o.getString("id"), num = s("chapter"), vol = s("volume"), title = a.optString("title", "").let { if (it == "null") "" else it },
            lang = a.optString("translatedLanguage"), group = group.ifBlank { "No Group" },
            pages = a.optInt("pages", 0), publishAt = a.optString("readableAt").ifBlank { a.optString("publishAt") }, mangaId = mid
        )
    }

    private fun base(lang: String, extra: List<Pair<String, String>>): MutableList<Pair<String, String>> {
        val q = ArrayList<Pair<String, String>>()
        RATINGS.forEach { q.add("contentRating[]" to it) }
        q.add("availableTranslatedLanguage[]" to lang)
        q.add("includes[]" to "cover_art")
        q.add("includes[]" to "author")
        q.addAll(extra)
        return q
    }

    // ---------------------------------------------------------------- daftar manga

    suspend fun list(q: MQuery, lang: String, offset: Int = 0, limit: Int = 20): MPage {
        val p = base(lang, emptyList())
        p.add("limit" to limit.toString())
        p.add("offset" to offset.toString())
        p.add("hasAvailableChapters" to "true")
        q.origLang.forEach { p.add("originalLanguage[]" to it) }
        q.tagId?.let { p.add("includedTags[]" to it) }
        if (!q.title.isNullOrBlank()) { p.add("title" to q.title.trim()); p.add("order[relevance]" to "desc") }
        else p.add("order[${q.order}]" to "desc")
        q.createdSince?.let { p.add("createdAtSince" to it) }
        val j = get("/manga", p)
        val arr = j.optJSONArray("data") ?: JSONArray()
        val out = ArrayList<Manga>(arr.length())
        for (i in 0 until arr.length()) runCatching { out.add(parseManga(arr.getJSONObject(i))) }
        return MPage(out, j.optInt("total", out.size))
    }

    /** Update terbaru: bab yang baru naik, satu entri per judul */
    suspend fun latest(lang: String, origLang: List<String>, want: Int = 8): List<LatestItem> {
        val p = ArrayList<Pair<String, String>>()
        p.add("limit" to "60")
        p.add("translatedLanguage[]" to lang)
        RATINGS.forEach { p.add("contentRating[]" to it) }
        origLang.forEach { p.add("originalLanguage[]" to it) }
        p.add("order[readableAt]" to "desc")
        p.add("includeFutureUpdates" to "0")
        p.add("includeExternalUrl" to "0")
        p.add("includeEmptyPages" to "0")
        p.add("includes[]" to "scanlation_group")
        val j = get("/chapter", p)
        val arr = j.optJSONArray("data") ?: JSONArray()
        val chapters = LinkedHashMap<String, MChapter>() // mangaId -> bab terbaru
        for (i in 0 until arr.length()) {
            val c = runCatching { parseChapter(arr.getJSONObject(i)) }.getOrNull() ?: continue
            if (c.mangaId.isNotBlank() && c.mangaId !in chapters) chapters[c.mangaId] = c
            if (chapters.size >= want + 4) break
        }
        if (chapters.isEmpty()) return emptyList()
        val ids = chapters.keys.toList()
        val mp = ArrayList<Pair<String, String>>()
        ids.forEach { mp.add("ids[]" to it) }
        mp.add("limit" to ids.size.coerceAtMost(100).toString())
        RATINGS.forEach { mp.add("contentRating[]" to it) }
        mp.add("includes[]" to "cover_art")
        mp.add("includes[]" to "author")
        val mj = get("/manga", mp)
        val marr = mj.optJSONArray("data") ?: JSONArray()
        val byId = HashMap<String, Manga>()
        for (i in 0 until marr.length()) runCatching { parseManga(marr.getJSONObject(i)) }.getOrNull()?.let { byId[it.id] = it }
        return ids.mapNotNull { id -> byId[id]?.let { LatestItem(it, chapters.getValue(id)) } }.take(want)
    }

    /** Semua judul (judul utama + alternatif semua bahasa) dari beberapa hasil teratas; dipakai buat pencarian lintas judul */
    suspend fun aliases(q: String): List<List<String>> {
        val p = ArrayList<Pair<String, String>>()
        RATINGS.forEach { p.add("contentRating[]" to it) }
        p.add("title" to q)
        p.add("limit" to "5")
        p.add("order[relevance]" to "desc")
        val arr = get("/manga", p).optJSONArray("data") ?: JSONArray()
        val out = ArrayList<List<String>>()
        for (i in 0 until arr.length()) {
            val at = arr.getJSONObject(i).optJSONObject("attributes") ?: continue
            val names = ArrayList<String>()
            at.optJSONObject("title")?.let { t -> t.keys().forEach { k -> t.optString(k).takeIf { it.isNotBlank() }?.let { names.add(it) } } }
            at.optJSONArray("altTitles")?.let { alts ->
                for (x in 0 until alts.length()) {
                    val o = alts.optJSONObject(x) ?: continue
                    o.keys().forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { names.add(it) } }
                }
            }
            out.add(names.distinct())
        }
        return out
    }

    suspend fun detail(id: String): Manga {
        val j = get(
            "/manga/$id",
            listOf("includes[]" to "cover_art", "includes[]" to "author", "includes[]" to "artist")
        )
        return parseManga(j.getJSONObject("data"))
    }

    /** Rating rata-rata (0..10) atau null */
    suspend fun rating(id: String): Double? = runCatching {
        val j = get("/statistics/manga/$id")
        val st = j.getJSONObject("statistics").getJSONObject(id)
        st.optJSONObject("rating")?.let { r -> if (r.isNull("bayesian")) null else r.optDouble("bayesian").takeIf { it > 0 } }
    }.getOrNull()

    /** Semua bab satu bahasa. Diambil bertahap (500 per permintaan); onPartial dipanggil tiap batch. */
    suspend fun chapters(mangaId: String, lang: String, onPartial: (List<MChapter>) -> Unit): List<MChapter> {
        val all = ArrayList<MChapter>()
        var offset = 0
        while (true) {
            val p = ArrayList<Pair<String, String>>()
            p.add("limit" to "500")
            p.add("offset" to offset.toString())
            p.add("translatedLanguage[]" to lang)
            RATINGS.forEach { p.add("contentRating[]" to it) }
            p.add("order[volume]" to "asc")
            p.add("order[chapter]" to "asc")
            p.add("includeExternalUrl" to "0")
            p.add("includeEmptyPages" to "0")
            p.add("includes[]" to "scanlation_group")
            val j = get("/manga/$mangaId/feed", p)
            val arr = j.optJSONArray("data") ?: JSONArray()
            for (i in 0 until arr.length()) runCatching { all.add(parseChapter(arr.getJSONObject(i), mangaId)) }
            val total = j.optInt("total", 0)
            offset += 500
            onPartial(tidy(all))
            if (offset >= total || arr.length() == 0 || offset >= 4000) break
        }
        return tidy(all)
    }

    /** Buang bab dobel (beda grup untuk nomor yang sama, ambil yang halamannya terbanyak) lalu urutkan */
    private fun tidy(list: List<MChapter>): List<MChapter> {
        val keyed = LinkedHashMap<String, MChapter>()
        var one = 0
        list.forEach { c ->
            val k = if (c.num == null) "one#${one++}" else "${c.vol ?: ""}|${c.num}"
            val old = keyed[k]
            if (old == null || c.pages > old.pages) keyed[k] = c
        }
        return keyed.values.sortedWith(compareBy<MChapter>({ it.num?.toFloatOrNull() ?: -1f }, { it.vol?.toFloatOrNull() ?: 0f }))
    }

    /** URL gambar halaman satu bab */
    suspend fun pages(chapterId: String, saver: Boolean): List<String> {
        val j = get("/at-home/server/$chapterId", cached = false)
        val base = j.getString("baseUrl")
        val ch = j.getJSONObject("chapter")
        val hash = ch.getString("hash")
        val key = if (saver) "dataSaver" else "data"
        val mode = if (saver) "data-saver" else "data"
        val arr = ch.optJSONArray(key) ?: JSONArray()
        return List(arr.length()) { "$base/$mode/$hash/${arr.getString(it)}" }
    }

    private var tagCache: Map<String, String>? = null

    /** Nama genre (lowercase) -> id tag */
    suspend fun tags(): Map<String, String> {
        tagCache?.let { return it }
        val j = get("/manga/tag")
        val arr = j.optJSONArray("data") ?: JSONArray()
        val m = HashMap<String, String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val n = pick(o.getJSONObject("attributes").optJSONObject("name"), "en")
            if (n.isNotBlank()) m[n.lowercase()] = o.getString("id")
        }
        tagCache = m
        return m
    }

    fun sinceDays(days: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC).format(Instant.now().minus(Duration.ofDays(days)))
}

/** "4 mnt", "3 jam", "2 hr", atau tanggal untuk yang lebih lama */
fun mgAgo(iso: String): String {
    if (iso.isBlank()) return ""
    return runCatching {
        val d = Duration.between(OffsetDateTime.parse(iso).toInstant(), Instant.now())
        val m = d.toMinutes()
        when {
            m < 1 -> tx("baru saja")
            m < 60 -> "$m " + tx("mnt")
            m < 60 * 24 -> "${m / 60} " + tx("jam")
            m < 60 * 24 * 30 -> "${m / 1440} " + tx("hr")
            m < 60 * 24 * 365 -> "${m / 43200} " + tx("bln")
            else -> "${m / 525600} " + tx("thn")
        }
    }.getOrDefault("")
}

// =====================================================================================
//  PENYIMPANAN LOKAL: pustaka, riwayat baca, progres, pengaturan
// =====================================================================================

class MangaProgress(val chapterId: String, val label: String, val page: Int, val total: Int, val at: Long)

class MangaStore private constructor(ctx: Context) {
    companion object {
        @Volatile private var inst: MangaStore? = null
        fun get(ctx: Context): MangaStore = inst ?: synchronized(this) { inst ?: MangaStore(ctx.applicationContext).also { inst = it } }
    }

    private val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---- pengaturan
    var lang by mutableStateOf(sp.getString("mg_lang", "id") ?: "id"); private set
    fun chooseLang(c: String) { lang = c; sp.edit().putString("mg_lang", c).apply() }

    /** 0 = gulir vertikal (webtoon), 1 = halaman kiri→kanan, 2 = halaman kanan→kiri (manga) */
    var readMode by mutableIntStateOf(sp.getInt("mg_mode", 0).coerceIn(0, 2)); private set
    fun chooseReadMode(m: Int) { readMode = m; sp.edit().putInt("mg_mode", m).apply() }

    var saver by mutableStateOf(sp.getBoolean("mg_saver", false)); private set
    fun chooseSaver(b: Boolean) { saver = b; sp.edit().putBoolean("mg_saver", b).apply() }

    /** Gerbang umur buat jenis Doujin (18+) */
    var adultOk by mutableStateOf(sp.getBoolean("mg_adult_ok", false)); private set
    var djApi by mutableStateOf(sp.getBoolean("mg_dj_api", false)); private set
    init { Doujin.allowApi = djApi }
    var djSite by mutableStateOf(sp.getBoolean("mg_dj_site", true)); private set
    init { Doujin.useDojing = djSite }
    var djTap by mutableStateOf(sp.getBoolean("mg_dj_tap", true)); private set
    init { Doujin.useKomiktap = djTap }
    fun chooseDjTap(v: Boolean) { djTap = v; Doujin.useKomiktap = v; sp.edit().putBoolean("mg_dj_tap", v).apply() }
    var djKd by mutableStateOf(sp.getBoolean("mg_dj_kd", true)); private set
    init { Doujin.useKomdew = djKd }
    fun chooseDjKd(v: Boolean) { djKd = v; Doujin.useKomdew = v; sp.edit().putBoolean("mg_dj_kd", v).apply() }
    var djArea by mutableStateOf(sp.getBoolean("mg_dj_area", true)); private set
    init { Doujin.useArea = djArea }
    fun chooseDjArea(v: Boolean) { djArea = v; Doujin.useArea = v; sp.edit().putBoolean("mg_dj_area", v).apply() }
    var djType by mutableStateOf(sp.getString("mg_dj_type", "") ?: ""); private set
    init { Doujin.typeFilter = djType }
    fun chooseDjType(v: String) { djType = v; Doujin.typeFilter = v; sp.edit().putString("mg_dj_type", v).apply() }
    fun chooseDjSite(v: Boolean) { djSite = v; Doujin.useDojing = v; sp.edit().putBoolean("mg_dj_site", v).apply() }
    fun chooseDjApi(v: Boolean) { djApi = v; Doujin.allowApi = v; sp.edit().putBoolean("mg_dj_api", v).apply() }
    fun confirmAdult() { adultOk = true; sp.edit().putBoolean("mg_adult_ok", true).apply() }

    var kind by mutableIntStateOf(sp.getInt("mg_kind", 0).coerceIn(0, MKinds.lastIndex).let { if (MKinds[it].langs == Doujin.LANGS && !adultOk) 0 else it }); private set
    fun chooseKind(i: Int) { kind = i; sp.edit().putInt("mg_kind", i).apply() }

    // ---- pustaka (disimpan) & riwayat
    val library = mutableStateListOf<Manga>()
    val history = mutableStateListOf<Manga>()
    private val progress = HashMap<String, MangaProgress>()   // mangaId -> progres terakhir
    private val readSet = HashSet<String>()                     // chapterId yang sudah selesai
    var tick by mutableIntStateOf(0); private set                // naik tiap progres berubah, biar UI ikut segar

    init { loadData() }

    /** Muat ulang dari penyimpanan (dipanggil Account setelah data dari cloud masuk) */
    fun reload() { library.clear(); history.clear(); progress.clear(); readSet.clear(); loadData(); tick++
        lang = sp.getString("mg_lang", "id") ?: "id"
        readMode = sp.getInt("mg_mode", 0).coerceIn(0, 2)
        saver = sp.getBoolean("mg_saver", false)
        djApi = sp.getBoolean("mg_dj_api", false); Doujin.allowApi = djApi
        djSite = sp.getBoolean("mg_dj_site", true); Doujin.useDojing = djSite
        djTap = sp.getBoolean("mg_dj_tap", true); Doujin.useKomiktap = djTap
        djKd = sp.getBoolean("mg_dj_kd", true); Doujin.useKomdew = djKd
        djArea = sp.getBoolean("mg_dj_area", true); Doujin.useArea = djArea
        djType = sp.getString("mg_dj_type", "") ?: ""; Doujin.typeFilter = djType
        kind = sp.getInt("mg_kind", 0).coerceIn(0, MKinds.lastIndex).let { if (MKinds[it].langs == Doujin.LANGS && !adultOk) 0 else it }
    }

    private fun loadData() {
        load("mg_lib", library)
        load("mg_hist", history)
        runCatching {
            val o = JSONObject(sp.getString("mg_prog", "{}") ?: "{}")
            o.keys().forEach { k ->
                val v = o.getJSONObject(k)
                progress[k] = MangaProgress(v.getString("c"), v.optString("l"), v.optInt("p"), v.optInt("t"), v.optLong("at"))
            }
        }
        runCatching { val a = JSONArray(sp.getString("mg_read", "[]") ?: "[]"); for (i in 0 until a.length()) readSet.add(a.getString(i)) }
    }

    private fun toJson(m: Manga) = JSONObject().put("id", m.id).put("t", m.title).put("c", m.cover ?: "").put("d", m.desc.take(600))
        .put("a", m.author).put("g", JSONArray(m.tags.take(8))).put("s", m.status).put("y", m.year ?: 0).put("o", m.origLang).put("src", m.sourceId).put("al", JSONArray(m.alts.take(6)))

    private fun fromJson(o: JSONObject) = Manga(
        id = o.getString("id"), title = o.optString("t"), cover = o.optString("c").ifBlank { null }, desc = o.optString("d"),
        author = o.optString("a"),
        tags = o.optJSONArray("g")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
        status = o.optString("s"), year = o.optInt("y").takeIf { it > 0 }, origLang = o.optString("o"),
        sourceId = o.optString("src").ifBlank { "mangadex" },
        alts = o.optJSONArray("al")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
    )

    private fun load(key: String, into: MutableList<Manga>) {
        runCatching {
            val a = JSONArray(sp.getString(key, "[]") ?: "[]")
            for (i in 0 until a.length()) into.add(fromJson(a.getJSONObject(i)))
        }
    }

    private fun save(key: String, list: List<Manga>) {
        val a = JSONArray(); list.forEach { a.put(toJson(it)) }
        sp.edit().putString(key, a.toString()).apply()
    }

    fun isSaved(id: String) = library.any { it.id == id }
    fun toggleSaved(m: Manga) {
        val i = library.indexOfFirst { it.id == m.id }
        if (i >= 0) library.removeAt(i) else library.add(0, m)
        save("mg_lib", library)
    }

    fun progressOf(mangaId: String): MangaProgress? { tick; return progress[mangaId] }
    fun isRead(chapterId: String): Boolean { tick; return chapterId in readSet }

    /** Dipanggil pembaca saat halaman berubah */
    fun setProgress(m: Manga, c: MChapter, page: Int, total: Int) {
        progress[m.id] = MangaProgress(c.id, c.label, page, total, System.currentTimeMillis())
        if (total > 0 && page >= total - 1 && readSet.add(c.id)) {
            sp.edit().putString("mg_read", JSONArray(readSet.toList().takeLast(3000)).toString()).apply()
        }
        val i = history.indexOfFirst { it.id == m.id }
        if (i != 0) {
            if (i > 0) history.removeAt(i)
            history.add(0, m)
            while (history.size > 60) history.removeAt(history.lastIndex)
            save("mg_hist", history)
        }
        saveProgress()
        tick++
    }

    private var lastSave = 0L
    private fun saveProgress() {
        val now = System.currentTimeMillis()
        if (now - lastSave < 1500) return
        lastSave = now
        flushProgress()
    }

    fun flushProgress() {
        val o = JSONObject()
        progress.forEach { (k, v) -> o.put(k, JSONObject().put("c", v.chapterId).put("l", v.label).put("p", v.page).put("t", v.total).put("at", v.at)) }
        sp.edit().putString("mg_prog", o.toString()).apply()
    }

    fun removeHistory(id: String) { history.removeAll { it.id == id }; save("mg_hist", history) }
    fun clearHistory() { history.clear(); save("mg_hist", history) }
}
