package com.lexiaa.music

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/** Model bacaan novel. Sumber tunggal: ArchNovel (archtranslation.com, lihat ArchApi.kt). */
data class NovelItem(
    val id: String,
    val title: String,
    val url: String,
    val cover: String? = null,
    val synopsis: String = "",
    val author: String = "",
    val genres: List<String> = emptyList(),
    val source: String = "arch"
)
data class NovelChapter(val title: String, val url: String, val date: String = "", val locked: Boolean = false)
data class NovelText(val title: String, val paragraphs: List<String>, val previous: String? = null, val next: String? = null)

/** Penanda paragraf berisi ilustrasi: "[[img]]" + url gambar. */
const val NOVEL_IMG = "[[img]]"

/** Pintu masuk tunggal ke sumber Arch, supaya UI tidak perlu tahu detail scraper-nya. */
object NovelScraper {
    fun init(ctx: Context) {
        val app = ctx.applicationContext
        // WebView tersembunyi milik Doujin dipakai bersama untuk fetch same-origin
        Doujin.WebApi.ctx = app
        ArchScraper.init(app)
    }

    suspend fun browse(country: String?, genre: String?, page: Int): List<NovelItem> = ArchScraper.browse(country, genre, page)
    suspend fun latest(page: Int = 1): List<NovelItem> = ArchScraper.latest(page)
    suspend fun search(query: String, page: Int = 1): List<NovelItem> =
        if (query.isBlank()) ArchScraper.latest(page) else ArchScraper.search(query, page)
    suspend fun detail(novel: NovelItem): Pair<NovelItem, List<NovelChapter>> = ArchScraper.detail(novel)
    suspend fun read(chapter: NovelChapter): NovelText = ArchScraper.read(chapter)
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
    /** Item lama dari SakuraNovel (sumber sudah dihapus) dilewati. */
    private fun load(key: String, into: MutableList<NovelItem>) {
        runCatching {
            val a = JSONArray(prefs.getString(key, "[]"))
            for (i in 0 until a.length()) {
                val n = from(a.getJSONObject(i))
                if (n.source.equals("arch", true) && n.url.contains("archtranslation.com")) into.add(n)
            }
        }
    }
    private fun save(key: String, list: List<NovelItem>) { val a = JSONArray(); list.forEach { a.put(json(it)) }; prefs.edit().putString(key, a.toString()).apply() }
    fun clearHistory() { history.clear(); save("history", history) }
    fun isSaved(n: NovelItem) = saved.any { it.id == n.id }
    fun toggle(n: NovelItem) { val i = saved.indexOfFirst { it.id == n.id }; if (i >= 0) saved.removeAt(i) else saved.add(0, n); save("saved", saved) }

    /** Item baru dilengkapi data lama (cover dll.) kalau field-nya kosong, supaya cover tidak hilang saat dibuka dari hasil pencarian. */
    private fun merged(n: NovelItem, old: NovelItem?): NovelItem =
        if (old == null) n else n.copy(
            cover = n.cover ?: old.cover,
            author = n.author.ifBlank { old.author },
            synopsis = n.synopsis.ifBlank { old.synopsis },
            genres = n.genres.ifEmpty { old.genres }
        )

    fun opened(n: NovelItem) {
        val old = history.firstOrNull { it.id == n.id } ?: saved.firstOrNull { it.id == n.id }
        val item = merged(n, old)
        history.removeAll { it.id == n.id }
        history.add(0, item)
        while (history.size > 60) history.removeAt(history.lastIndex)
        save("history", history)
        // novel tersimpan ikut diperbarui (cover/info terbaru)
        val si = saved.indexOfFirst { it.id == n.id }
        if (si >= 0 && saved[si] != item) { saved[si] = item; save("saved", saved) }
    }
}
