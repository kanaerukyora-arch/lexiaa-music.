package com.lexiaa.music

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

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
data class NovelChapter(val title: String, val url: String, val date: String = "")
data class NovelText(val title: String, val paragraphs: List<String>, val previous: String? = null, val next: String? = null)

enum class NovelSource(val label: String, val base: String) {
    SAKURA("SakuraNovel", "https://sakuranovel.id"),
    MG("MGNovel", "https://mgnovel.id")
}

private val novelHttp = OkHttpClient.Builder()
    .connectTimeout(18, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
    .followRedirects(true).build()

private fun abs(base: String, raw: String?): String? = raw?.trim()?.takeIf { it.isNotBlank() }?.let {
    runCatching { java.net.URL(java.net.URL(base), it).toString() }.getOrNull()
}

private fun Element.firstText(vararg selectors: String): String = selectors.firstNotNullOfOrNull { s ->
    selectFirst(s)?.text()?.trim()?.takeIf { it.isNotBlank() }
}.orEmpty()

private fun Element.firstAttr(attr: String, vararg selectors: String): String? = selectors.firstNotNullOfOrNull { s ->
    selectFirst(s)?.attr(attr)?.takeIf { it.isNotBlank() }
}

object NovelScraper {
    private suspend fun document(url: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
            .header("Accept-Language", "id-ID,id;q=0.9,en;q=0.7").build()
        novelHttp.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("Situs merespons ${r.code}")
            Jsoup.parse(r.body?.string().orEmpty(), url)
        }
    }

    suspend fun search(source: NovelSource, query: String, page: Int = 1): List<NovelItem> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val url = if (query.isBlank()) "${source.base}/page/$page/" else "${source.base}/?s=$q"
        return parseCatalog(source, document(url))
    }

    suspend fun latest(source: NovelSource): List<NovelItem> = parseCatalog(source, document(source.base))

    private fun parseCatalog(source: NovelSource, doc: org.jsoup.nodes.Document): List<NovelItem> {
        val candidates = linkedSetOf<Element>()
        listOf(".listupd .bs", ".listupd .bsx", ".utao", ".bs", ".page-item-detail", "article", ".post", ".c-tabs-item__content", ".novel-item", ".book-item").forEach { sel ->
            doc.select(sel).forEach { candidates.add(it) }
        }
        return candidates.mapNotNull { card ->
            val a = card.selectFirst("a[href]") ?: return@mapNotNull null
            val href = abs(source.base, a.attr("href")) ?: return@mapNotNull null
            val title = card.firstText(".tt", ".post-title", ".entry-title", ".title", "h3", "h2").ifBlank { a.attr("title").ifBlank { a.text() } }.trim()
            if (title.length < 2 || href == source.base || title.equals("read more", true)) return@mapNotNull null
            val coverRaw = card.firstAttr("data-src", "img") ?: card.firstAttr("src", "img") ?: card.firstAttr("srcset", "img")?.substringBefore(' ')
            NovelItem(href, title, href, abs(source.base, coverRaw), card.firstText(".excerpt", ".summary", ".entry-summary"), source = source.name.lowercase())
        }.distinctBy { it.url }.take(40)
    }

    suspend fun detail(source: NovelSource, novel: NovelItem): Pair<NovelItem, List<NovelChapter>> {
        val doc = document(novel.url)
        val root = doc.selectFirst(".seriestu, .seriestitl, .infox, .entry-content, .post-content, article") ?: doc.body()
        val title = root.firstText("h1", ".entry-title", ".seriestu-title") .ifBlank { novel.title }
        val synopsis = root.firstText(".entry-content", ".desc", ".description", ".synopsis", ".summary")
        val author = root.firstText(".author", ".fmed b", ".author-content")
        val genres = root.select(".mgen a, .genre a, .genres a, a[rel=tag]").map { it.text() }.filter { it.isNotBlank() }.distinct().take(12)
        val cover = root.selectFirst(".thumb img, .seriestu-cover img, img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }
        val updated = novel.copy(title = title, synopsis = synopsis, author = author, genres = genres, cover = abs(source.base, cover) ?: novel.cover)
        val chapterLinks = linkedSetOf<Element>()
        listOf(".eplister a[href]", ".chapter-list a[href]", ".wp-manga-chapter a[href]", ".listing-chapters_wrap a[href]", ".cl ul li a[href]", ".bxcl ul li a[href]", ".chapters a[href]").forEach { doc.select(it).forEach(chapterLinks::add) }
        if (chapterLinks.isEmpty()) doc.select("a[href]").filter { a ->
            val t = a.text().lowercase()
            (t.contains("chapter") || t.contains("bab ") || t.contains("prolog") || t.contains("epilog")) && a.attr("href").contains(source.base.substringAfter("//"))
        }.forEach(chapterLinks::add)
        val chapters = chapterLinks.mapNotNull { a ->
            val href = abs(source.base, a.attr("href")) ?: return@mapNotNull null
            val label = a.text().trim().ifBlank { a.attr("title") }
            if (label.isBlank()) null else NovelChapter(label, href, a.parent()?.selectFirst(".date, time")?.text().orEmpty())
        }.distinctBy { it.url }.take(500)
        return updated to chapters
    }

    suspend fun read(source: NovelSource, chapter: NovelChapter): NovelText {
        val doc = document(chapter.url)
        val root = doc.selectFirst(".reading-content, .entry-content, .chapter-content, .text-left, .text-container, .reading, .post-content, article") ?: doc.body()
        root.select("script,style,iframe,form,nav,header,footer,.ads,.advertisement,.sharedaddy,.social-share,.navigation").remove()
        val paragraphs = root.select("p, blockquote, h2, h3").map { it.text().trim() }.filter { it.length > 1 }
            .distinct().take(1500)
        val body = if (paragraphs.isNotEmpty()) paragraphs else root.text().split(Regex("\\n{2,}")).map { it.trim() }.filter { it.length > 1 }.take(1500)
        val links = doc.select("a[href]")
        fun chapterLink(vararg words: String): String? = links.firstOrNull { a -> words.any { a.text().trim().lowercase().contains(it) } }?.attr("href")?.let { abs(source.base, it) }
        return NovelText(doc.selectFirst("h1, .entry-title, .chapter-title")?.text()?.trim().orEmpty().ifBlank { chapter.title }, body, chapterLink("previous", "sebelumnya", "prev"), chapterLink("next", "selanjutnya"))
    }
}

class NovelStore private constructor(ctx: Context) {
    companion object {
        @Volatile private var instance: NovelStore? = null
        fun get(ctx: Context): NovelStore = instance ?: synchronized(this) { instance ?: NovelStore(ctx.applicationContext).also { instance = it } }
    }
    private val prefs = ctx.getSharedPreferences("lexiaa_novel", Context.MODE_PRIVATE)
    val saved = mutableStateListOf<NovelItem>()
    val history = mutableStateListOf<NovelItem>()
    init { load("saved", saved); load("history", history) }
    private fun json(n: NovelItem) = JSONObject().put("id", n.id).put("title", n.title).put("url", n.url).put("cover", n.cover ?: "").put("synopsis", n.synopsis).put("author", n.author).put("source", n.source).put("genres", JSONArray(n.genres))
    private fun from(o: JSONObject) = NovelItem(o.optString("id"), o.optString("title"), o.optString("url"), o.optString("cover").ifBlank { null }, o.optString("synopsis"), o.optString("author"), o.optJSONArray("genres")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList(), o.optString("source", "sakura"))
    private fun load(key: String, into: MutableList<NovelItem>) { runCatching { val a = JSONArray(prefs.getString(key, "[]")); for (i in 0 until a.length()) into.add(from(a.getJSONObject(i))) } }
    private fun save(key: String, list: List<NovelItem>) { val a = JSONArray(); list.forEach { a.put(json(it)) }; prefs.edit().putString(key, a.toString()).apply() }
    fun isSaved(n: NovelItem) = saved.any { it.id == n.id }
    fun toggle(n: NovelItem) { val i = saved.indexOfFirst { it.id == n.id }; if (i >= 0) saved.removeAt(i) else saved.add(0, n); save("saved", saved) }
    fun opened(n: NovelItem) { history.removeAll { it.id == n.id }; history.add(0, n); while (history.size > 60) history.removeAt(history.lastIndex); save("history", history) }
}
