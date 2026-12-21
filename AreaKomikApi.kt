package com.lexiaa.music

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.IOException

// =====================================================================================
//  AREAKOMIK (areakomik.com) - tema kustom (bukan MangaStream), HTML dari server.
//   daftar : .komik-card (a[href=/series/<slug>/], .card-title, img, .type-badge, .rating-badge, .chapter-row a)
//   filter : tipe lewat path /manga/ /manhwa/ /manhua/ /lokal/ /toon/ (+ /page/N/), cari /?s=kata
//   detail : .series-meta h1, "Status :" / "Type :", .genre-tag, #lin-sinopsis, .chapter-row[data-num] a.chapter-link
//   baca   : img.chapter-img (halaman 1 biasanya watermark situs -> dilewati)
//  ID: manga "dj:ak~<slug>", bab "dj:ak~<slug-bab>"
// =====================================================================================

class AreaKomik : MsSite("ak~", "areakomik.com", "AreaKomik", "chapter-") {
    private fun seriesSlug(href: String): String? =
        Regex("^/series/([^/?#]+)/?$").find(runCatching { java.net.URI(href).path.orEmpty() }.getOrDefault(""))?.groupValues?.get(1)

    private class Row(val manga: Manga, val chHref: String, val chLabel: String)

    private fun rows(root: org.jsoup.nodes.Element): List<Row> {
        val out = ArrayList<Row>()
        for (c in root.select(".komik-card")) {
            val a = if (c.tagName() == "a") c else c.selectFirst("a[href*=/series/]")
            val slug = a?.absUrl("href")?.let { seriesSlug(it) } ?: continue
            val title = (c.selectFirst(".card-title")?.text() ?: c.attr("title")).trim()
            if (title.isBlank()) continue
            val id = Doujin.PREFIX + tagId + slug
            c.selectFirst(".rating-badge")?.text()?.let { Regex("(\\d+(?:[.,]\\d+)?)").find(it)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() }?.let { Doujin.ratings[id] = it }
            val ch = c.selectFirst(".chapter-row a[href*=/chapter/]")
            out.add(Row(Manga(id = id, title = title, cover = imgOf(c.selectFirst("img")), origLang = "ja", sourceId = Doujin.SRC), ch?.absUrl("href").orEmpty(), ch?.text()?.trim().orEmpty()))
        }
        return out.distinctBy { it.manga.id }
    }

    private fun num(label: String) = Regex("(\\d+(?:[.,]\\d+)?)").find(label)?.groupValues?.get(1)?.replace(',', '.')

    private fun chapterOf(href: String, num: String?, mangaId: String, date: String = ""): MChapter {
        val slug = runCatching { java.net.URI(href).path.orEmpty() }.getOrDefault(href).trim('/').removePrefix("chapter/")
        return MChapter(id = Doujin.PREFIX + tagId + slug, num = num, vol = null, title = "", lang = "id", group = label, pages = 0, publishAt = date, mangaId = mangaId)
    }

    /** type: "" = semua, atau manga|manhwa|manhua|lokal|toon */
    suspend fun listTyped(term: String?, page: Int, type: String): MsListing {
        val path = when {
            !term.isNullOrBlank() -> (if (page > 1) "/page/$page/" else "/") + "?s=" + java.net.URLEncoder.encode(term, "UTF-8")
            type.isNotBlank() -> if (page > 1) "/$type/page/$page/" else "/$type/"
            else -> if (page > 1) "/page/$page/" else "/"
        }
        val (u, body) = fetch(path, H1)
        val doc = Jsoup.parse(body, u)
        var list = rows(doc).map { it.manga }
        if (!term.isNullOrBlank() && type.isNotBlank()) list = list.filter { true } // pencarian situs tidak punya filter tipe
        if (list.isEmpty() && page == 1 && term.isNullOrBlank()) throw IOException("$label: daftar judul nggak terbaca")
        if (page == 1 && list.size > 5) pageSize = list.size
        val next = doc.select("a[href]").any { it.attr("href").contains("/page/${page + 1}") }
        return MsListing(list, next)
    }

    override suspend fun list(term: String?, page: Int): MsListing = listTyped(term, page, "")

    suspend fun latestTyped(type: String): List<LatestItem> {
        val (u, body) = fetch(if (type.isBlank()) "/" else "/$type/", H1)
        return rows(Jsoup.parse(body, u)).mapNotNull { r ->
            if (r.chHref.isBlank()) return@mapNotNull null
            LatestItem(r.manga, chapterOf(r.chHref, num(r.chLabel), r.manga.id))
        }
    }

    override suspend fun latest(): List<LatestItem> = latestTyped("")

    override suspend fun detail(m: Manga): Manga {
        val slug = slugOfId(m.id)
        val (u, body) = fetch("/series/$slug/", H6)
        val d = Jsoup.parse(body, u)
        fun meta(label: String): String = d.select(".meta-item").firstOrNull { it.selectFirst("strong")?.text()?.trim()?.startsWith(label, true) == true }
            ?.let { it.text().substringAfter(":").trim() }.orEmpty()
        val syn = d.selectFirst("#lin-sinopsis")?.select("p")?.joinToString("\n") { it.text() }?.trim().orEmpty().takeUnless { it.contains("belum tersedia", true) }.orEmpty()
        return m.copy(
            title = d.selectFirst(".series-meta h1, h1")?.text()?.trim().orEmpty().ifBlank { m.title },
            cover = d.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.startsWith("http") } ?: m.cover,
            desc = syn.ifBlank { m.desc },
            tags = (listOf(meta("Type")) + d.select(".genre-tag").map { it.text().trim() }).filter { it.isNotBlank() }.distinct().take(12).ifEmpty { m.tags },
            status = meta("Status").ifBlank { m.status }
        )
    }

    override suspend fun chapters(m: Manga): List<MChapter> {
        val slug = slugOfId(m.id)
        val (u, body) = fetch("/series/$slug/", H6)
        val d = Jsoup.parse(body, u)
        val out = ArrayList<MChapter>()
        for (r in d.select(".chapter-row")) {
            val a = r.selectFirst("a.chapter-link[href], a[href*=/chapter/]") ?: continue
            val n = r.attr("data-num").ifBlank { num(r.selectFirst(".chap-num")?.text().orEmpty()).orEmpty() }.ifBlank { null }
            out.add(chapterOf(a.absUrl("href"), n, m.id, r.selectFirst(".chap-date")?.text()?.trim().orEmpty()))
        }
        return if (out.all { it.num?.toDoubleOrNull() != null }) out.distinctBy { it.id }.sortedBy { it.num!!.toDouble() } else out.distinctBy { it.id }.asReversed()
    }

    override suspend fun pages(c: MChapter): List<String> {
        val (u, body) = fetch("/chapter/${slugOfId(c.id)}/", H6)
        val d = Jsoup.parse(body, u)
        val imgs = d.select("img.chapter-img").mapNotNull { img ->
            listOf("data-src", "data-lazy-src", "src").map { img.absUrl(it).ifBlank { img.attr(it) }.trim() }.firstOrNull { it.startsWith("http") }
        }.filterNot { it.contains("wm-chapter-areakomik") }.distinct()
        return imgs.ifEmpty { throw IOException("$label: gambar bab nggak ketemu") }
    }
}

val AreaKomikSite = AreaKomik()
