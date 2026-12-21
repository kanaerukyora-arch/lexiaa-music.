package com.lexiaa.music

import android.annotation.SuppressLint
import android.content.Context
import android.util.LruCache
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URL
import kotlin.coroutines.resume

/**
 * Sumber "ArchNovel" = archtranslation.com (Archives Novel).
 *
 * Kenapa lewat WebView: API situs (/wp-json/archnovel/v1/...) menolak request dari luar (403 / bot detection), padahal
 * halaman situs sendiri memanggilnya lewat JavaScript. Jadi:
 *  - katalog (/browse, paginasi & pencarian) dan daftar bab (accordion "Volume N") dibaca dari DOM hasil render WebView
 *  - isi chapter memakai HTML server-render (SSR) yang sudah memuat teks lengkap -> diambil lewat fetch() same-origin
 *    dari WebView persisten milik Doujin (cepat), cadangan: render penuh lewat WebView
 * Tidak ada nama class CSS yang dipakai sebagai syarat mutlak: parser sengaja longgar supaya tahan perubahan tema.
 */
internal object ArchScraper {
    const val ORIGIN = "https://archtranslation.com"
    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private const val TTL_CATALOG = 10 * 60_000L
    private const val TTL_DETAIL = 30 * 60_000L
    private const val TTL_CHAPTER = 6 * 3_600_000L
    private const val TTL_SITEMAP = 30 * 60_000L

    @Volatile private var appCtx: Context? = null
    private val gate = Mutex() // satu WebView Arch aktif dalam satu waktu (hemat memori, hindari saling ganggu)
    private val listCache = LruCache<String, Pair<Long, List<NovelItem>>>(24)
    private val detailCache = LruCache<String, Pair<Long, Pair<NovelItem, List<NovelChapter>>>>(12)
    private val htmlCache = LruCache<String, Pair<Long, String>>(16)
    @Volatile private var sitemapCache: Pair<Long, List<String>>? = null

    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    // ---------------------------------------------------------------- WebView helper

    private fun unquote(raw: String?): String =
        if (raw == null || raw == "null") "" else runCatching { JSONTokener(raw).nextValue().toString() }.getOrDefault(raw)

    private suspend fun js(wv: WebView, code: String): String = suspendCancellableCoroutine { c ->
        wv.evaluateJavascript(code) { c.resume(unquote(it)) }
    }

    private suspend fun waitUntil(wv: WebView, cond: String, timeoutMs: Long): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (js(wv, "(function(){try{return !!($cond)}catch(e){return false}})()") == "true") return true
            delay(400)
        }
        return false
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun <T> withPage(url: String, block: suspend (WebView) -> T): T = gate.withLock {
        withContext(Dispatchers.Main) {
            val ctx = appCtx ?: error("Scraper Arch belum diinisialisasi")
            val wv = WebView(ctx)
            try {
                wv.settings.javaScriptEnabled = true
                wv.settings.domStorageEnabled = true
                wv.settings.userAgentString = UA
                wv.settings.blockNetworkImage = true
                wv.webViewClient = WebViewClient()
                wv.layout(0, 0, 1080, 2200) // WebView tak terpasang di layar: beri ukuran supaya layout mobile (innerText, rect) normal
                wv.loadUrl(url)
                block(wv)
            } finally {
                runCatching { wv.stopLoading(); wv.destroy() }
            }
        }
    }

    // ---------------------------------------------------------------- JS yang dijalankan di halaman

    /** Ambil semua kartu novel (link /novel/{slug}) di halaman: katalog, hasil cari, dst. */
    private const val EXTRACT_CARDS = """(function(){
var seen={},out=[];
[].slice.call(document.querySelectorAll('a[href*="/novel/"]')).forEach(function(a){
  var u;try{u=new URL(a.href)}catch(e){return}
  var m=u.pathname.match(/^\/novel\/([^\/]+)\/?/);
  if(!m||u.pathname.replace(/\/+/g,'/').split('/').filter(Boolean).length!==2)return;
  var key=m[1];if(seen[key])return;
  var img=a.querySelector('img');
  var lines=(a.innerText||a.textContent||'').split('\n').map(function(s){return s.replace(/\s+/g,' ').trim()}).filter(Boolean);
  if(!lines.length&&!img)return;
  var cover='';
  if(img){cover=img.currentSrc||img.getAttribute('data-src')||img.src||'';if(/^data:/.test(cover))cover='';}
  var h=a.querySelector('h1,h2,h3,h4');
  seen[key]=1;
  out.push({slug:key,url:u.origin+'/novel/'+key,title:h?(h.innerText||h.textContent||'').trim():'',alt:img?(img.getAttribute('alt')||''):'',aria:a.getAttribute('title')||a.getAttribute('aria-label')||'',lines:lines,cover:cover});
});
return JSON.stringify(out);
})()"""

    /** Beranda: semua kartu novel + nama bagian (h2) tempat kartu itu berada. Kartu = leluhur terbesar yang hanya memuat satu novel. */
    private const val EXTRACT_HOME = """(function(){
var heads=[].slice.call(document.querySelectorAll('h2,h3')).filter(function(h){return h.tagName==='H2'||/^\s*top novel/i.test(h.textContent||'');});
function sec(a){var s='';for(var i=0;i<heads.length;i++){if(heads[i].compareDocumentPosition(a)&4)s=(heads[i].innerText||heads[i].textContent||'').replace(/\s+/g,' ').trim();else break;}return s;}
function slugOf(a){try{var u=new URL(a.href);var p=u.pathname.split('/').filter(Boolean);if(p.length===2&&p[0]==='novel')return p[1];}catch(e){}return '';}
function slugsIn(el){var m={},n=0;[].slice.call(el.querySelectorAll('a[href*="/novel/"]')).forEach(function(a){var s=slugOf(a);if(s&&!m[s]){m[s]=1;n++;}});return n;}
var seen={},out=[];
[].slice.call(document.querySelectorAll('a[href*="/novel/"]')).forEach(function(a){
  var slug=slugOf(a);if(!slug)return;
  var sc=sec(a),key=sc+'|'+slug;if(seen[key])return;seen[key]=1;
  var el=a;
  for(var i=0;i<6;i++){var p=el.parentElement;if(!p||p===document.body||p.querySelector('h2'))break;if(slugsIn(p)>1)break;el=p;}
  var img=el.querySelector('img');var cover='';
  if(img){cover=img.currentSrc||img.getAttribute('data-src')||img.src||'';if(/^data:/.test(cover))cover='';}
  var h=el.querySelector('h3');
  var ca=el.querySelector('a[href*="/chapter/"]');
  var lines=(el.innerText||el.textContent||'').split('\n').map(function(s){return s.replace(/\s+/g,' ').trim();}).filter(Boolean);
  out.push({sec:sc,slug:slug,url:location.origin+'/novel/'+slug,title:h?(h.innerText||h.textContent||'').trim():'',alt:img?(img.getAttribute('alt')||''):'',aria:a.getAttribute('title')||'',lines:lines,cover:cover,chu:ca?ca.href:'',cht:ca?(ca.innerText||ca.textContent||'').replace(/\s+/g,' ').trim():''});
});
return JSON.stringify(out);
})()"""

    /** Fungsi bantu untuk halaman novel (accordion volume & daftar bab); disimpan di window.__lx. */
    private const val INSTALL_LX = """(function(){
var L={};
L.hs=function(){return [].slice.call(document.querySelectorAll('h2,h3'));};
L.range=function(){var hs=L.hs(),s=null,e=null;for(var i=0;i<hs.length;i++){var t=hs[i].textContent||'';if(!s){if(/daftar/i.test(t)&&/(bab|volume|arc)/i.test(t))s=hs[i];}else if(/(diskusi|komentar)/i.test(t)){e=hs[i];break;}}return {s:s,e:e};};
L.inR=function(n){var r=L.range();if(!r.s)return true;if(!(r.s.compareDocumentPosition(n)&4))return false;if(r.e&&(r.e.compareDocumentPosition(n)&4))return false;return true;};
L.vols=function(){var all=L.hs().filter(function(h){return h.tagName==='H3'&&L.inR(h)&&!h.closest('a');});var m=all.filter(function(h){return /^\s*(volume|vol\b|arc|season|musim|part|jilid|book|buku|semua|bab)/i.test(h.textContent||'');});return m.length?m:all;};
L.links=function(){return [].slice.call(document.querySelectorAll('a[href*="/chapter/"]')).filter(L.inR);};
L.countVol=function(i){var hs=L.vols(),h=hs[i],nx=hs[i+1],n=0;if(!h)return 0;var ls=L.links();for(var k=0;k<ls.length;k++){var a=ls[k];if(!(h.compareDocumentPosition(a)&4))continue;if(nx&&(nx.compareDocumentPosition(a)&4))continue;n++;}return n;};
L.more=function(){var bs=[].slice.call(document.querySelectorAll('button,a,[role=button]')).filter(function(b){if(b.closest('a[href*="/chapter/"]'))return false;var t=(b.innerText||'').trim();if(!t||t.length>40)return false;if(/(sedikit|tutup|sembunyi|less|hide)/i.test(t))return false;return /(muat|lihat|tampilkan|selengkapnya|load more|show more)/i.test(t)&&L.inR(b);});return bs.length?bs[0]:null;};
L.dump=function(){var hs=L.vols();var nodes=[].slice.call(document.querySelectorAll('h2,h3,a[href*="/chapter/"]'));var out=[];var vol='';nodes.forEach(function(n){if(n.tagName==='A'){if(!L.inR(n))return;var t=(n.innerText||n.textContent||'').replace(/\s+/g,' ').trim();out.push({v:vol,u:n.href,t:t,l:/(premium|terkunci|koin|🔒)/i.test(t)});}else if(hs.indexOf(n)>=0){vol=(n.innerText||n.textContent||'').replace(/\s+/g,' ').trim();}});return JSON.stringify(out);};
window.__lx=L;
return 'ok';
})()"""

    private fun clickPageJs(n: Int): String = """(function(n){
function tx(e){return (e.innerText||e.textContent||'').replace(/\s+/g,' ').trim();}
var a=[].slice.call(document.querySelectorAll('button,a,[role=button]')).filter(function(e){return tx(e)===String(n)});
if(!a.length)a=[].slice.call(document.querySelectorAll('li,span,div')).filter(function(e){return e.children.length===0&&tx(e)===String(n)});
if(a.length){a[a.length-1].click();return 'ok';}
var nx=[].slice.call(document.querySelectorAll('button,a,[role=button]')).filter(function(e){var t=tx(e);return (t.length<=12&&/(›|»|next|selanjutnya|berikutnya)/i.test(t))||/(next|selanjutnya|berikutnya)/i.test(e.getAttribute('aria-label')||'');});
if(nx.length){nx[nx.length-1].click();return 'next';}
return 'none';
})(""" + n + ")"

    private fun typeSearchJs(q: String): String = """(function(q){
var ins=[].slice.call(document.querySelectorAll('input')).filter(function(i){var t=(i.getAttribute('placeholder')||'')+' '+(i.getAttribute('aria-label')||'');return /(cari|search)/i.test(t)&&i.type!=='hidden';});
if(!ins.length)return 'none';
var vis=ins.filter(function(i){var r=i.getBoundingClientRect();return r.width>0&&r.height>0;});
var inp=(vis.length?vis:ins)[0];
inp.focus();
var set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;
set.call(inp,q);
inp.dispatchEvent(new Event('input',{bubbles:true}));
return 'ok';
})(""" + JSONObject.quote(q) + ")"

    // ---------------------------------------------------------------- Katalog & pencarian

    private val badgeRe = Regex("(?i)(JP|KR|CN|EN|ID|LN|WN|ORI|MTL|MTLE|HTL|AI Cover|AI Assist|Ongoing|Completed|Hiatus|Drop|Dropped|Tamat)")
    private val numRe = Regex("(\\d+(?:\\.\\d+)?)")
    private val relTimeRe = Regex("(?i)(\\d+\\s*(detik|menit|jam|hari|minggu|bulan|tahun|d|j|h|bln|thn|mnt|mgg)\\s*(yang\\s*)?lalu)")
    private val statRe = Regex("(?i)[\\d.,]+\\s*[kKmM]?")
    private val chLineRe = Regex("(?i)(v\\d+\\s*)?(ch|bab|epi|ex|ss|kp|vol|chapter)\\b.*")
    private val idxRe = Regex("\\d+\\s*/\\s*\\d+")
    private val plusRe = Regex("\\+\\d+")

    private val genreWords = listOf(
        "action", "adventure", "comedy", "drama", "fantasy", "harem", "romance", "yuri", "game world", "academy", "horror", "mystery",
        "school life", "slice of life", "sci-fi", "supernatural", "tragedy", "isekai", "seinen", "shounen", "shoujo ai", "shoujo", "martial arts",
        "xianxia", "xuanhuan", "wuxia", "psychological", "ecchi", "mature", "historical", "reincarnation", "yandere", "light novel", "school",
        "time travel", "gaming", "magic", "military", "urban fantasy", "villainess", "medieval", "apocalypse", "cohabitation", "childhood friend"
    ).sortedByDescending { it.length }

    /** Baris yang isinya cuma chip genre (mis. "ComedyHarem+4"): kembalikan daftar genre yang ditemukan, atau null kalau bukan baris genre. */
    private fun genresOfLine(l: String): List<String>? {
        var rest = l.lowercase().replace(plusRe, "")
        val found = ArrayList<String>()
        for (g in genreWords) if (rest.contains(g)) { found.add(g.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }); rest = rest.replace(g, "") }
        return if (found.isNotEmpty() && rest.isBlank()) found else null
    }

    private fun prettySlug(slug: String): String =
        slug.split('-').filter { it.isNotBlank() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    private fun coverFor(slug: String): String = "$ORIGIN/wp-content/uploads/covers/cover_$slug-768x960.webp"

    private fun slugsOf(json: String): List<String> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.optString("slug")?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        return out
    }

    private fun strList(a: JSONArray?): List<String> {
        val out = ArrayList<String>()
        if (a != null) for (k in 0 until a.length()) out.add(a.optString(k))
        return out
    }

    private fun isPlain(l: String) = !badgeRe.matches(l) && !statRe.matches(l) && !chLineRe.matches(l) && !idxRe.matches(l) && !plusRe.matches(l) && !l.contains("views", true) && !relTimeRe.containsMatchIn(l) && genresOfLine(l) == null

    /** Satu kartu novel (hasil EXTRACT_CARDS / EXTRACT_HOME) -> NovelItem. */
    private fun cardItem(o: JSONObject): NovelItem? {
        val slug = o.optString("slug")
        val url = o.optString("url")
        if (slug.isBlank() || url.isBlank()) return null
        val lines = strList(o.optJSONArray("lines"))
        val title = listOf(o.optString("title"), o.optString("alt").takeUnless { it.startsWith("Latar Belakang") }.orEmpty(), o.optString("aria").removePrefix("Buka novel").trim())
            .firstOrNull { it.length > 2 }
            ?: lines.filter { isPlain(it) }.maxByOrNull { it.length }
            ?: prettySlug(slug)
        val badges = lines.filter { badgeRe.matches(it) }.distinct()
        val author = lines.firstOrNull { it != title && isPlain(it) && it.length in 2..60 && !it.equals("Buka novel $title", true) }.orEmpty()
        val lastCh = lines.firstOrNull { chLineRe.matches(it) && it.length < 24 }
        val views = lines.firstOrNull { it.contains("views", true) }?.substringBefore('•')?.trim()
        val rating = lines.firstOrNull { Regex("\\d\\.\\d").matches(it) }?.let { "⭐ $it" }
        val info = (badges + listOfNotNull(rating, lastCh, views)).joinToString(" · ")
        val genres = lines.mapNotNull { genresOfLine(it) }.flatten().distinct().take(4)
        val cover = o.optString("cover").takeIf { it.startsWith("http") } 
        return NovelItem(url, title, url, cover, info, author, genres, "arch")
    }

    private fun parseCards(json: String): List<NovelItem> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<NovelItem>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { cardItem(it) }?.let { out.add(it.copy(cover = it.cover ?: coverFor(it.url.substringAfterLast('/')))) }
        return out
    }

    private suspend fun cardsReady(wv: WebView): Boolean =
        waitUntil(wv, "document.querySelectorAll('a[href*=\"/novel/\"]').length>=4", 30_000)

    suspend fun latest(page: Int): List<NovelItem> {
        val key = "browse:$page"
        listCache.get(key)?.let { (t, v) -> if (System.currentTimeMillis() - t < TTL_CATALOG) return v }
        val items = try {
            browseLive(null, null, page)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            // WebView gagal / tombol halaman tak ketemu -> cadangan: daftar slug dari sitemap (tanpa cover)
            val fb = runCatching { sitemapPage(page) }.getOrDefault(emptyList())
            if (fb.isEmpty()) throw e else fb
        }
        if (items.isNotEmpty()) listCache.put(key, System.currentTimeMillis() to items)
        return items
    }

    /** Jelajah dengan filter negara (JP / KR,CN,EN / ID, lewat URL) dan/atau genre (klik tombol filter di halaman). */
    suspend fun browse(country: String?, genre: String?, page: Int): List<NovelItem> {
        if (country == null && genre == null) return latest(page)
        val key = "browse:" + country.orEmpty() + ":" + genre.orEmpty() + ":" + page
        listCache.get(key)?.let { (t, v) -> if (System.currentTimeMillis() - t < TTL_CATALOG) return v }
        val items = browseLive(country, genre, page)
        if (items.isNotEmpty()) listCache.put(key, System.currentTimeMillis() to items)
        return items
    }

    private fun clickGenreJs(g: String): String = """(function(g){
function tx(e){return (e.innerText||e.textContent||'').replace(/\s+/g,' ').trim();}
var gl=g.toLowerCase();
var bs=[].slice.call(document.querySelectorAll('button,a,[role=button],label,li,span')).filter(function(e){var t=tx(e);return t.toLowerCase().indexOf(gl)===0&&/^\d+/.test(t.substring(g.length).trim())&&/^\d+/.test(t.substring(g.length).trim())&&t.substring(g.length).trim().replace(/\d/g,'')==='';});
if(!bs.length)return 'none';
bs.sort(function(a,b){var pa=/^(BUTTON|A)/.test(a.tagName)?0:1,pb=/^(BUTTON|A)/.test(b.tagName)?0:1;return pa-pb||tx(a).length-tx(b).length;});
bs[0].click();return 'ok';
})(""" + JSONObject.quote(g) + ")"

    private const val OPEN_ALL_GENRES_JS = """(function(){
var b=[].slice.call(document.querySelectorAll('button,a,[role=button]')).filter(function(e){var t=(e.innerText||e.textContent||'').trim();return /^lihat semua/i.test(t)&&/genre/i.test(t);});
if(b.length){b[0].click();return 'ok';}return 'none';
})()"""

    private suspend fun browseLive(country: String?, genre: String?, page: Int): List<NovelItem> =
        withPage(ORIGIN + "/browse" + (if (country != null) "?country=$country" else "")) { wv ->
            if (!cardsReady(wv)) error("Katalog Arch tidak termuat (situs lambat atau menahan WebView)")
            delay(1200)
            if (genre != null) {
                val before0 = slugsOf(js(wv, EXTRACT_CARDS))
                var r = js(wv, clickGenreJs(genre))
                if (r != "ok") { js(wv, OPEN_ALL_GENRES_JS); delay(900); r = js(wv, clickGenreJs(genre)) }
                if (r != "ok") error("Genre \"$genre\" tidak ketemu di filter Arch")
                var ch = false
                val st = System.currentTimeMillis()
                while (System.currentTimeMillis() - st < 12_000L) {
                    delay(500)
                    val now = slugsOf(js(wv, EXTRACT_CARDS))
                    if (now.isNotEmpty() && now != before0) { ch = true; break }
                }
                if (!ch) error("Filter genre \"$genre\" tidak mengubah daftar")
                delay(800)
            }
            if (page > 1) {
                var before = slugsOf(js(wv, EXTRACT_CARDS))
                var changed = false
                var step = 0
                while (step <= page && !changed) {
                    step++
                    val r = js(wv, clickPageJs(page))
                    if (r == "none") error("Tombol halaman $page di katalog Arch tidak ketemu")
                    if (r == "next") { // nomor halaman target belum tampil: maju satu halaman dulu, lalu cari lagi
                        delay(1500)
                        before = slugsOf(js(wv, EXTRACT_CARDS))
                        continue
                    }
                    val start = System.currentTimeMillis()
                    while (System.currentTimeMillis() - start < 12_000L) {
                        delay(500)
                        val now = slugsOf(js(wv, EXTRACT_CARDS))
                        if (now.isNotEmpty() && now != before) { changed = true; break }
                    }
                    if (!changed) error("Halaman $page katalog Arch tidak berganti")
                }
                if (!changed) error("Halaman $page katalog Arch tidak ketemu")
                delay(600)
            }
            parseCards(js(wv, EXTRACT_CARDS))
        }

    // ---------------------------------------------------------------- Beranda (hero, update terbaru, top Jepang, KR/CN/EN, lokal, populer)

    class ArchUpdate(val item: NovelItem, val chapter: String, val ago: String)
    class ArchHome(
        val hero: List<NovelItem>, val latest: List<ArchUpdate>, val japan: List<NovelItem>,
        val intl: List<NovelItem>, val local: List<NovelItem>, val popular: List<NovelItem>
    )

    @Volatile private var homeCache: Pair<Long, ArchHome>? = null

    /** Beranda situs (HTML server-render): satu kali muat memberi semua bagian. */
    suspend fun home(force: Boolean = false): ArchHome {
        homeCache?.let { (t, h) -> if (!force && System.currentTimeMillis() - t < TTL_CATALOG) return h }
        val json = withPage("$ORIGIN/") { wv ->
            if (!waitUntil(wv, "document.querySelectorAll('a[href*=\"/novel/\"]').length>=8", 30_000)) error("Beranda Arch tidak termuat (situs lambat atau menahan WebView)")
            delay(1500)
            js(wv, EXTRACT_HOME)
        }
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: error("Beranda Arch tidak terbaca")
        val hero = ArrayList<NovelItem>(); val latest = ArrayList<ArchUpdate>(); val japan = ArrayList<NovelItem>()
        val intl = ArrayList<NovelItem>(); val local = ArrayList<NovelItem>(); val popular = ArrayList<NovelItem>()
        val covers = HashMap<String, String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val item = cardItem(o) ?: continue
            val sec = o.optString("sec").lowercase()
            val slug = o.optString("slug")
            if (item.cover != null && sec.isNotEmpty() && !sec.startsWith("top novel")) covers[slug] = item.cover
            when {
                sec.isEmpty() -> if (hero.none { it.url == item.url }) hero.add(item)
                sec.contains("rilisan") -> {
                    val lines = strList(o.optJSONArray("lines"))
                    val ch = lines.firstOrNull { chLineRe.matches(it) && it.length < 24 }.orEmpty()
                    val ago = lines.firstNotNullOfOrNull { relTimeRe.find(it)?.value }.orEmpty()
                    if (latest.none { it.item.url == item.url }) latest.add(ArchUpdate(item, ch, ago))
                }
                sec.contains("top japan") -> if (japan.none { it.url == item.url }) japan.add(item)
                sec.contains("korean") -> if (intl.none { it.url == item.url }) intl.add(item)
                sec.contains("lokal") -> if (local.none { it.url == item.url }) local.add(item)
                sec.startsWith("top novel") -> if (popular.none { it.url == item.url }) popular.add(item)
            }
        }
        fun fill(l: List<NovelItem>) = l.map { it.copy(cover = it.cover ?: covers[it.url.substringAfterLast('/')] ?: coverFor(it.url.substringAfterLast('/'))) }
        val res = ArchHome(fill(hero), latest.map { ArchUpdate(fill(listOf(it.item))[0], it.chapter, it.ago) }, fill(japan), fill(intl), fill(local), fill(popular))
        if (res.latest.isEmpty() && res.japan.isEmpty() && res.intl.isEmpty()) error("Beranda Arch kosong (struktur halaman berubah?)")
        homeCache = System.currentTimeMillis() to res
        return res
    }

    suspend fun search(query: String, page: Int): List<NovelItem> {
        if (page > 1) return emptyList()
        val q = query.trim()
        if (q.isBlank()) return latest(1)
        val key = "search:" + q.lowercase()
        listCache.get(key)?.let { (t, v) -> if (System.currentTimeMillis() - t < TTL_CATALOG) return v }
        val live = try {
            searchLive(q)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { emptyList() }
        val res = if (live.isNotEmpty()) live else sitemapSearch(q)
        if (res.isNotEmpty()) listCache.put(key, System.currentTimeMillis() to res)
        return res
    }

    /** Ketik di kolom cari situs (typeahead) lalu baca kartu yang muncul. */
    private suspend fun searchLive(q: String): List<NovelItem> = withPage("$ORIGIN/browse") { wv ->
        if (!cardsReady(wv)) error("Katalog Arch tidak termuat")
        delay(1500)
        val initial = slugsOf(js(wv, EXTRACT_CARDS))
        if (js(wv, typeSearchJs(q)) != "ok") error("Kolom cari Arch tidak ketemu")
        var found = false
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 9_000L) {
            delay(600)
            val s = slugsOf(js(wv, EXTRACT_CARDS))
            if (s.isNotEmpty() && s != initial) { found = true; break }
        }
        if (!found) return@withPage emptyList<NovelItem>()
        delay(900) // biarkan hasil typeahead selesai muncul
        val items = parseCards(js(wv, EXTRACT_CARDS))
        val fresh = items.filter { it.url.substringAfterLast('/') !in initial }
        if (fresh.isNotEmpty()) fresh else items
    }

    // ---------------------------------------------------------------- Cadangan: sitemap (daftar slug novel, tanpa cover)

    private suspend fun sitemapSlugs(): List<String> {
        sitemapCache?.let { (t, l) -> if (System.currentTimeMillis() - t < TTL_SITEMAP) return l }
        val xml = Doujin.WebApi.get(ORIGIN, "/sitemap.xml")
        val re = Regex("<loc>\\s*https://archtranslation\\.com/novel/([^/<\\s]+)\\s*</loc>")
        val slugs = re.findAll(xml).map { it.groupValues[1] }.distinct().toList()
        if (slugs.isEmpty()) error("Sitemap Arch kosong")
        sitemapCache = System.currentTimeMillis() to slugs
        return slugs
    }

    private fun slugItem(slug: String): NovelItem {
        val url = "$ORIGIN/novel/$slug"
        return NovelItem(url, prettySlug(slug), url, coverFor(slug), "Info & cover dimuat saat dibuka", "", emptyList(), "arch")
    }

    private suspend fun sitemapPage(page: Int): List<NovelItem> {
        val all = sitemapSlugs()
        val from = (page - 1) * 24
        if (from >= all.size) return emptyList()
        return all.subList(from, minOf(all.size, from + 24)).map { slugItem(it) }
    }

    private suspend fun sitemapSearch(q: String): List<NovelItem> {
        val tokens = q.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        return sitemapSlugs().filter { s -> val flat = s.replace('-', ' '); tokens.all { flat.contains(it) } }.take(30).map { slugItem(it) }
    }

    // ---------------------------------------------------------------- Detail novel + daftar bab

    private data class Row(val vol: String, val url: String, val text: String, val locked: Boolean)

    private fun labelValue(doc: Document, label: String): String {
        val el = doc.select("*").firstOrNull { it.ownText().trim().equals(label, true) } ?: return ""
        val parent = el.parent() ?: return ""
        return parent.text().replaceFirst(Regex("(?i)^\\s*" + Regex.escape(label) + "\\s*"), "").trim()
    }

    suspend fun detail(novel: NovelItem): Pair<NovelItem, List<NovelChapter>> {
        detailCache.get(novel.url)?.let { (t, v) -> if (System.currentTimeMillis() - t < TTL_DETAIL) return v }
        val (html, rows) = withPage(novel.url) { wv ->
            if (!waitUntil(wv, "document.querySelector('h1')!=null&&document.readyState==='complete'", 30_000)) error("Halaman novel Arch tidak termuat")
            delay(2000) // beri waktu hydrate supaya klik accordion bekerja
            js(wv, INSTALL_LX)
            val n = js(wv, "String(__lx.vols().length)").toIntOrNull() ?: 0
            for (i in 0 until n) {
                if ((js(wv, "String(__lx.countVol($i))").toIntOrNull() ?: 0) > 0) continue // sudah terbuka
                js(wv, "(function(){__lx.vols()[$i].click();return '1'})()")
                if (!waitUntil(wv, "__lx.countVol($i)>0", 5_000)) {
                    js(wv, "(function(){var h=__lx.vols()[$i];var p=h&&(h.closest('button,[role=button],summary')||h.parentElement);if(p)p.click();return '1'})()")
                    waitUntil(wv, "__lx.countVol($i)>0", 4_000)
                }
            }
            // tombol "muat lebih banyak" di dalam daftar bab (kalau ada)
            var guard = 0
            while (guard < 25) {
                guard++
                val before = js(wv, "String(__lx.links().length)").toIntOrNull() ?: 0
                if (js(wv, "(function(){var b=__lx.more();if(!b)return '0';b.click();return '1'})()") != "1") break
                if (!waitUntil(wv, "__lx.links().length>$before", 4_000)) break
            }
            val dump = js(wv, "__lx.dump()")
            val page = js(wv, "document.documentElement.outerHTML")
            val list = ArrayList<Row>()
            val arr = runCatching { JSONArray(dump) }.getOrNull()
            if (arr != null) for (k in 0 until arr.length()) {
                val o = arr.optJSONObject(k) ?: continue
                list.add(Row(o.optString("v"), o.optString("u"), o.optString("t"), o.optBoolean("l")))
            }
            Pair(page, list)
        }
        val doc = Jsoup.parse(html, novel.url)
        val title = doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() } ?: novel.title
        val cover = doc.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.startsWith("http") } ?: novel.cover ?: coverFor(novel.url.substringAfterLast('/'))
        val author = labelValue(doc, "Author").ifBlank { novel.author }
        val type = labelValue(doc, "Type")
        val status = labelValue(doc, "Status")
        val genreLinks = doc.select("a[href*=genre]").map { it.text().trim() }.filter { it.isNotBlank() && it.length < 28 }.distinct()
        val genres = (listOf(type, status) + genreLinks).filter { it.isNotBlank() }.distinct().ifEmpty { novel.genres }
        val synopsis = run {
            val parts = ArrayList<String>()
            var started = false
            for (e in doc.select("h1, h2, p")) {
                if (e.tagName() == "h1") { started = true; continue }
                if (!started) continue
                if (e.tagName() == "h2" && e.text().contains("daftar", true)) break
                if (e.tagName() != "p") continue
                val t = e.text().trim()
                if (t.length < 25 || t.contains("Baca tanpa iklan", true) || t.startsWith("Iklan", true)) continue
                parts.add(t)
            }
            parts.joinToString("\n\n").ifBlank { doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty() }.ifBlank { novel.synopsis }
        }
        val updated = novel.copy(title = title, cover = cover, author = author, genres = genres, synopsis = synopsis)
        val chapters = buildChapters(rows)
        val result = updated to chapters
        if (chapters.isNotEmpty()) detailCache.put(novel.url, System.currentTimeMillis() to result)
        return result
    }

    private fun numOf(s: String): Double? = numRe.find(s)?.value?.toDoubleOrNull()

    private fun buildChapters(rows: List<Row>): List<NovelChapter> {
        val seen = HashSet<String>()
        val groups = LinkedHashMap<String, MutableList<Row>>()
        for (r in rows) {
            val u = r.url.substringBefore('#').substringBefore('?')
            if (u.isBlank() || !seen.add(u)) continue
            groups.getOrPut(r.vol) { ArrayList() }.add(r.copy(url = u))
        }
        // tiap volume diurutkan naik (bab 1..N); kalau situs menampilkan terbaru-di-atas, balik
        val ordered = LinkedHashMap<String, List<Row>>()
        for ((vol, list) in groups) {
            val a = list.firstOrNull()?.let { numOf(cleanLabel(it.text)) }
            val b = list.lastOrNull()?.let { numOf(cleanLabel(it.text)) }
            ordered[vol] = if (list.size > 1 && a != null && b != null && a > b) list.reversed() else list
        }
        var keys = ordered.keys.toList()
        val vnums = keys.map { numOf(it) }
        if (keys.size > 1 && vnums.all { it != null }) keys = keys.sortedBy { numOf(it) }
        val multi = keys.size > 1
        val out = ArrayList<NovelChapter>()
        for (vol in keys) {
            for (r in ordered[vol].orEmpty()) {
                val rel = relTimeRe.find(r.text)?.value.orEmpty()
                var label = cleanLabel(r.text)
                if (label.isBlank()) label = prettySlug(r.url.substringAfterLast('/'))
                val full = if (multi && vol.isNotBlank()) "$vol · $label" else label
                out.add(NovelChapter(full, r.url, rel, r.locked))
            }
        }
        return out.take(6000)
    }

    private fun cleanLabel(t: String): String =
        t.replace(relTimeRe, "").replace("🔒", "").replace(Regex("(?i)\\b(premium|terkunci)\\b"), "").replace(Regex("\\s+"), " ").trim()

    // ---------------------------------------------------------------- Baca chapter

    private fun pathOf(url: String): String = runCatching { URL(url).file.ifBlank { "/" } }.getOrDefault(url)

    private suspend fun fetchHtml(url: String): String {
        try {
            val h = Doujin.WebApi.get(ORIGIN, pathOf(url))
            if (h.length > 500) return h
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { /* lanjut ke WebView penuh */ }
        return renderHtml(url)
    }

    private suspend fun renderHtml(url: String): String = withPage(url) { wv ->
        waitUntil(wv, "document.querySelectorAll('p,img').length>3", 25_000)
        delay(600)
        js(wv, "document.documentElement.outerHTML")
    }

    suspend fun read(chapter: NovelChapter): NovelText {
        val url = chapter.url
        val cached = htmlCache.get(url)
        val html = if (cached != null && System.currentTimeMillis() - cached.first < TTL_CHAPTER) cached.second
        else fetchHtml(url).also { htmlCache.put(url, System.currentTimeMillis() to it) }
        var res = parseChapter(Jsoup.parse(html, url), chapter)
        if (res == null) {
            // HTML mentah tidak memuat teks -> render penuh
            val full = renderHtml(url)
            res = parseChapter(Jsoup.parse(full, url), chapter)
            if (res != null) htmlCache.put(url, System.currentTimeMillis() to full)
        }
        if (res == null) {
            htmlCache.remove(url)
            val locked = chapter.locked || html.contains("khusus premium", true) || html.contains("bab terkunci", true)
            error(if (locked) "Chapter ini terkunci (khusus Premium di ArchNovel). Pilih chapter lain atau ganti sumber." else "Isi chapter Arch tidak terbaca dari halaman ini.")
        }
        return res
    }

    private val junkRe = Regex("(?i)(^iklan\\b|baca tanpa iklan|diterjemahkan resmi|hanya baca di portal|archtranslation\\.com|menit baca|^bagaimana perasaanmu|^hak cipta karya asli|suka\\(\\d+\\))")
    private val BLOCK_TAGS = setOf("p", "img", "figure", "picture")
    private val sepRe = Regex("(?:\\s|◇|◆|\\*|✦|\\\\u25c7)+")

    private fun parseChapter(doc: Document, chapter: NovelChapter): NovelText? {
        val h1 = doc.selectFirst("h1")
        val title = h1?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty().ifBlank { chapter.title }
        val prev = doc.select("a[href*=\"/chapter/\"]").firstOrNull { it.text().contains("Sebelumnya", true) || it.text().trim().equals("Prev", true) }?.absUrl("href")?.takeIf { it.startsWith("http") }
        val next = doc.select("a[href*=\"/chapter/\"]").firstOrNull { val t = it.text(); t.contains("Selanjutnya", true) || t.contains("Berikutnya", true) || t.contains("Next", true) }?.absUrl("href")?.takeIf { it.startsWith("http") }
        doc.select("script,style,noscript,svg,button,form,iframe,nav").remove()
        // wadah isi = elemen dengan anak paling banyak yang berupa paragraf ATAU gambar (chapter ilustrasi nyaris tanpa <p>)
        fun blocks(e: Element) = e.children().count { it.tagName() in BLOCK_TAGS || (it.tagName() == "div" && it.selectFirst("img") != null) }
        val root: Element? = doc.select("div, article, section, main")
            .maxByOrNull { e -> blocks(e) }
            ?.takeIf { r -> blocks(r) >= 3 }
        val out = ArrayList<String>()
        fun addText(raw: String) {
            val t = raw.replace("u25c7", "◇").replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()
            if (t.isBlank() || junkRe.containsMatchIn(t)) return
            out.add(if (sepRe.matches(t)) "◇ ◇ ◇" else t)
        }
        fun addImg(img: Element) {
            val cands = listOf("data-src", "data-lazy-src", "data-original", "src").map { img.absUrl(it) }
            val src = cands.firstOrNull { it.startsWith("http") }.orEmpty()
            if (src.isNotBlank() && !src.contains("avatar", true) && !src.contains("/icons/", true) && out.lastOrNull() != NOVEL_IMG + src) out.add(NOVEL_IMG + src)
        }
        fun addFrom(el: Element) {
            when (el.tagName()) {
                "p", "blockquote", "h2", "h3", "h4", "li" -> { el.select("img").forEach { addImg(it) }; addText(el.text()) }
                "img" -> addImg(el)
                else -> {
                    if (el.children().isNotEmpty()) {
                        addText(el.ownText())
                        el.children().forEach { addFrom(it) }
                    } else addText(el.text())
                }
            }
        }
        if (root != null) root.children().forEach { addFrom(it) }
        else {
            val base = h1?.parent()?.parent() ?: doc.body()
            base.wholeText().split('\n').forEach { addText(it) }
        }
        // baris pertama sering mengulang subjudul bab -> buang
        val sub = title.substringAfter(':', "").trim()
        if (out.isNotEmpty() && sub.isNotBlank() && out[0].equals(sub, true)) out.removeAt(0)
        if (out.count { !it.startsWith(NOVEL_IMG) } < 2 && out.none { it.startsWith(NOVEL_IMG) }) return null
        return NovelText(title, out.take(3000), prev, next)
    }
}
