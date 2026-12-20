package com.lexiaa.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup
import java.net.URI

// =====================================================================================
//  RESOLVER VIDEO
//  Halaman episode biasanya cuma ngasih <iframe> ke host pihak ketiga (Blogger, Pixeldrain, Mp4upload,
//  StreamWish, dll). Di sini iframe itu dibuka SENDIRI oleh aplikasi, link video aslinya (.m3u8 / .mp4)
//  diambil, dan daftar kualitasnya (360p / 480p / 720p / 1080p) disusun. Hasilnya diputar langsung oleh
//  ExoPlayer di dalam aplikasi; halaman web sumber nggak pernah ditampilkan.
//  Host yang pemutarnya pakai proteksi khusus (DRM, captcha, token JS rumit) akan dilewati.
// =====================================================================================

private inline fun <T> rTry(block: () -> T): T? =
    try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

private val qualityRe = Regex("(?<![0-9A-Za-z])(1080|720|480|360|240)p?(?![0-9A-Za-z])")
private val mediaRe = Regex("(?i)\\.(m3u8|mp4)(\\?|#|$)|master\\.txt|/hls\\.php\\?")
private val directRe = Regex("""https?://[^\s"'<>\\]+?\.(?:m3u8|mp4)(?![A-Za-z0-9_.\-/])(?:\?[^\s"'<>\\]*)?""")
private val objRe = Regex("""\{[^{}]{1,700}\}""")
private val fileKey = Regex("""(?:file|src|url|source)["']?\s*:\s*["']([^"']+)["']""")
private val qualKey = Regex("""(?:label|res|quality|size|height)["']?\s*:\s*["']?(\d{3,4})""")
private val kvRe = Regex("""(?:file|src|source|hls\d?|video_url|videoUrl|stream|url|link|wurl|vurl)["']?\s*[:=]\s*["']([^"']+)["']""")
private val packedRe = Regex("""\}\('((?:[^'\\]|\\.)*)',\s*(\d+),\s*(\d+),\s*'((?:[^'\\]|\\.)*)'\.split\('\|'\)""", RegexOption.DOT_MATCHES_ALL)
private val genericNameRe = Regex("(?i)^(server|mirror|langsung|player|stream|video|link)?\\s*\\d*$")

/** Tebak kualitas dari teks ("720p", "Full HD", "HD"...). 0 = nggak ketahuan. */
fun qualityOfText(s: String): Int {
    qualityRe.find(s)?.let { return it.groupValues[1].toInt() }
    val l = s.lowercase()
    return when {
        Regex("full\\s*hd|\\bfhd\\b").containsMatchIn(l) -> 1080
        Regex("\\bhd\\b").containsMatchIn(l) -> 720
        Regex("\\bsd\\b").containsMatchIn(l) -> 480
        else -> 0
    }
}

private fun bucket(h: Int): Int = when {
    h >= 1000 -> 1080
    h >= 640 -> 720
    h >= 420 -> 480
    h >= 300 -> 360
    else -> 240
}

private fun isHls(u: String) = u.contains(".m3u8", true) || u.contains("master.txt", true) || u.contains("/hls.php?", true)

private fun hostOrigin(url: String): String =
    rTry { val u = URI(url); u.scheme + "://" + u.host + "/" } ?: (url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore("/") + "/")

private fun hostNice(url: String): String {
    val h = rTry { URI(url).host }.orEmpty().lowercase().removePrefix("www.")
    val parts = h.split('.')
    return if (parts.size >= 2) parts[parts.size - 2] else h
}

/** "Wibufile 720p" -> "Wibufile". Label generik ("Server 1") ditambah nama host biar tetap unik. */
fun serverNameOf(label: String, url: String): String {
    val cleaned = label
        .replace(qualityRe, "")
        .replace(Regex("(?i)\\b(full\\s*hd|fhd|hd|sd)\\b"), "")
        .replace(Regex("[\\[\\]()\\-|•·:]+"), " ")
        .replace(Regex("\\s+"), " ").trim()
    val host = hostNice(url)
    return if (cleaned.isBlank() || genericNameRe.matches(cleaned)) "$cleaned $host".trim() else cleaned
}

private class Found(val url: String, val quality: Int)

object AnimeResolver {
    private val gate = Semaphore(4)

    /** Ubah kandidat mentah (iframe/embed/link) jadi daftar video langsung. Yang gagal diurai dibuang. */
    suspend fun resolve(cands: List<AStream>, pageUrl: String): List<AStream> = coroutineScope {
        val pageRef = hostOrigin(pageUrl)
        val lists = cands.filter { !it.page }.take(14).map { c ->
            async {
                gate.withPermit {
                    withTimeoutOrNull(18_000) {
                        try { resolveOne(c, pageRef, 0) }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { AnimeHttp.note("resolve gagal ${c.url}: ${e.message}"); emptyList<AStream>() }
                    } ?: emptyList()
                }
            }
        }.awaitAll()
        val seen = HashSet<String>()
        val out = ArrayList<AStream>()
        for (l in lists) for (s in l) if (seen.add(s.server + "|" + s.quality)) out.add(s)
        AnimeHttp.note("resolver: ${cands.size} kandidat -> ${out.size} video (${out.map { it.server + " " + it.quality }.take(8)})")
        out
    }

    private suspend fun resolveOne(c: AStream, pageRef: String, depth: Int): List<AStream> {
        val url = c.url
        val ref = c.referer.ifBlank { pageRef }
        val server = serverNameOf(c.label, url)
        val baseQ = if (c.quality > 0) c.quality else qualityOfText(c.label)
        if (mediaRe.containsMatchIn(url)) return direct(url, ref, server, baseQ, depth)

        val host = rTry { URI(url).host }.orEmpty().lowercase()
        if (host.endsWith("pixeldrain.com") || host.endsWith("pixeldrain.net")) {
            val id = Regex("/(?:u|api/file)/([A-Za-z0-9]+)").find(url)?.groupValues?.get(1)
            if (id != null) return listOf(AStream(server, "https://pixeldrain.com/api/file/$id", true, quality = baseQ, referer = "https://pixeldrain.com/", server = server))
        }
        if (depth > 2) return emptyList()
        if (Regex("dood|ds2play|d0o0d|dsvplay|d-s\\.io|doply|playmogo").containsMatchIn(host)) {
            val d = rTry { dood(url, server, baseQ) }.orEmpty()
            if (d.isNotEmpty()) return d
        }

        if (host.contains("streamtape") || host.contains("strtape") || host.contains("stape") || host.contains("tapecontent")) {
            val t = rTry { streamtape(url, server, baseQ) }.orEmpty()
            if (t.isNotEmpty()) return t
        }

        val html = AnimeHttp.get(url, ref)
        if (html.contains("VIDEO_CONFIG") || html.contains("googlevideo")) {
            val b = blogger(html, server)
            if (b.isNotEmpty()) return b
        }
        val found = extract(html, url)
        if (found.isNotEmpty()) {
            val embedRef = hostOrigin(url)
            val out = ArrayList<AStream>()
            for (f in found) out.addAll(direct(f.url, embedRef, server, if (f.quality > 0) f.quality else baseQ, depth + 1))
            return out
        }
        // iframe di dalam iframe
        val doc = Jsoup.parse(html, url)
        for (f in doc.select("iframe[src]").take(3)) {
            val src = f.absUrl("src")
            if (src.isBlank() || src.startsWith("about:")) continue
            val r = rTry { resolveOne(AStream(c.label, src, false, referer = hostOrigin(url)), pageRef, depth + 1) }.orEmpty()
            if (r.isNotEmpty()) return r
        }
        return emptyList()
    }

    /** Link langsung. Kalau .m3u8 master, pecah per resolusi supaya bisa dipilih 360p/480p/720p */
    private suspend fun direct(url: String, ref: String, server: String, q0: Int, depth: Int = 0): List<AStream> {
        val q = if (q0 > 0) q0 else qualityOfText(url.substringBefore('?').substringAfterLast('/'))
        if (!isHls(url)) {
            // URL berakhiran .mp4 belum tentu video (mis. halaman file-host). Cek content-type-nya dulu.
            val pr = rTry { AnimeHttp.probe(url, ref) }
            if (pr != null) {
                if (pr.first.startsWith("error:")) return emptyList()
                if (pr.first.contains("html") || pr.first.contains("text")) return fromPage(pr.second, url, server, q, depth)
            }
            return listOf(AStream(server, url, true, quality = q, referer = ref, server = server))
        }
        val single = AStream(server, url, true, quality = q, referer = ref, server = server, hls = true)
        val body = rTry { AnimeHttp.get(url, ref) }
        if (body == null || !body.contains("#EXT-X-STREAM-INF")) return listOf(single)
        val out = ArrayList<AStream>()
        out.add(single.copy(quality = 0)) // "Auto": biar ExoPlayer yang adaptif
        val lines = body.lines()
        val seen = HashSet<Int>()
        for (i in lines.indices) {
            val l = lines[i]
            if (!l.startsWith("#EXT-X-STREAM-INF")) continue
            val h = Regex("RESOLUTION=\\d+x(\\d+)").find(l)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim() ?: continue
            val abs = rTry { URI(url).resolve(uri).toString() } ?: continue
            val qq = bucket(h)
            if (seen.add(qq)) out.add(AStream(server, abs, true, quality = qq, referer = ref, server = server, hls = true))
        }
        return out
    }

    /** Halaman (bukan video) yang nyamar jadi link .mp4: cari link video asli di dalamnya */
    private suspend fun fromPage(html: String, pageUrl: String, server: String, q: Int, depth: Int): List<AStream> {
        if (depth > 2 || html.isBlank()) return emptyList()
        val out = ArrayList<AStream>()
        for (f in extract(html, pageUrl)) {
            if (f.url == pageUrl) continue
            out.addAll(direct(f.url, hostOrigin(pageUrl), server, if (f.quality > 0) f.quality else q, depth + 1))
        }
        return out
    }

    /** Blogger: VIDEO_CONFIG berisi play_url per format (itag 18 = 360p, 22 = 720p, dst) */
    private fun blogger(html: String, server: String): List<AStream> {
        val t = html.replace("\\u003d", "=").replace("\\u0026", "&").replace("\\/", "/")
        val re = Regex("\"play_url\"\\s*:\\s*\"([^\"]+)\"[^{}]*?\"format_id\"\\s*:\\s*(\\d+)")
        val itag = mapOf(18 to 360, 22 to 720, 37 to 1080, 59 to 480, 78 to 480, 35 to 480, 43 to 360, 34 to 360, 36 to 240, 17 to 240)
        val out = ArrayList<AStream>()
        val seen = HashSet<Int>()
        for (m in re.findAll(t)) {
            val q = itag[m.groupValues[2].toIntOrNull() ?: 0] ?: 0
            if (seen.add(q)) out.add(AStream(server, m.groupValues[1], true, quality = q, referer = "https://www.blogger.com/", server = server))
        }
        // cadangan: format JSON-nya beda -> cari langsung URL googlevideo, kualitas dari parameter itag
        if (out.isEmpty()) {
            val gv = Regex("https://[^\"\\\\\\s'<>]+googlevideo\\.com/videoplayback[^\"\\\\\\s'<>]*")
            for (m in gv.findAll(t)) {
                val tag = Regex("[?&]itag=(\\d+)").find(m.value)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val q = itag[tag] ?: 0
                if (seen.add(q)) out.add(AStream(server, m.value, true, quality = q, referer = "https://www.blogger.com/", server = server))
            }
        }
        if (out.isEmpty()) {
            AnimeHttp.note("blogger kosong: len=${html.length} VIDEO_CONFIG=${html.contains("VIDEO_CONFIG")} play_url=${html.contains("play_url")} googlevideo=${html.contains("googlevideo")} streams=" +
                Regex("(?is)streams.{0,160}").find(html)?.value?.replace(Regex("\\s+"), " "))
        }
        return out
    }

    /** Streamtape: link video disusun JS dari dua potongan string (potongan kedua dipotong substring(n)) */
    private suspend fun streamtape(url: String, server: String, baseQ: Int): List<AStream> {
        val embed = url.replace("/v/", "/e/")
        val origin = hostOrigin(embed)
        val html = AnimeHttp.get(embed, origin)
        val re = Regex("""(?:robotlink|ideoooolink|norobotlink)['"]\)\.innerHTML\s*=\s*['"]([^'"]*)['"]\s*\+\s*\(?\s*['"]([^'"]*)['"]\s*\)?\.substring\((\d+)\)""")
        val m = re.findAll(html).lastOrNull() ?: return emptyList()
        val tail = m.groupValues[2].let { it.substring(m.groupValues[3].toInt().coerceAtMost(it.length)) }
        var u = m.groupValues[1] + tail
        if (u.startsWith("//")) u = "https:$u"
        if (!u.startsWith("http")) return emptyList()
        if (!u.contains("stream=1")) u += "&stream=1"
        return listOf(AStream(server, u, true, quality = baseQ, referer = origin, server = server))
    }

    /** DoodStream: ambil base dari /pass_md5/, tempel 10 karakter acak + token */
    private suspend fun dood(url: String, server: String, baseQ: Int): List<AStream> {
        val embed = url.replace("/d/", "/e/")
        val origin = hostOrigin(embed)
        val html = AnimeHttp.get(embed, origin)
        val pm = Regex("/pass_md5/[^'\"]+").find(html)?.value ?: return emptyList()
        val token = pm.substringAfterLast('/')
        val base = AnimeHttp.get(origin.trimEnd('/') + pm, embed).trim()
        if (!base.startsWith("http")) return emptyList()
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val rnd = (1..10).map { chars.random() }.joinToString("")
        return listOf(AStream(server, "$base$rnd?token=$token&expiry=${System.currentTimeMillis()}", true, quality = baseQ, referer = origin, server = server))
    }

    // ------------------------------------------------------------ ekstraksi generik dari HTML/JS pemutar

    private fun extract(htmlIn: String, base: String): List<Found> {
        var text = htmlIn.replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&")
        val unpacked = unpackAll(text)
        if (unpacked.isNotEmpty()) text += "\n" + unpacked.replace("\\/", "/")
        val out = LinkedHashMap<String, Int>()
        fun add(raw: String, q: Int) {
            var u = raw.trim()
            if (u.startsWith("//")) u = "https:$u"
            if (!u.startsWith("http")) u = rTry { URI(base).resolve(u).toString() }.orEmpty()
            if (u.isBlank() || !mediaRe.containsMatchIn(u)) return
            val old = out[u]
            if (old == null || (old == 0 && q > 0)) out[u] = q
        }
        // {file:"...", label:"720p"}
        for (m in objRe.findAll(text)) {
            val s = m.value
            val f = fileKey.find(s)?.groupValues?.get(1) ?: continue
            val q = qualKey.find(s)?.groupValues?.get(1)?.toIntOrNull()?.let { bucket(it) } ?: 0
            add(f, q)
        }
        for (m in kvRe.findAll(text)) add(m.groupValues[1], 0)
        for (m in directRe.findAll(text)) add(m.value, 0)
        return out.map { Found(it.key, if (it.value > 0) it.value else qualityOfText(it.key.substringBefore('?').substringAfterLast('/'))) }
    }

    /** JS "packed" (eval(function(p,a,c,k,e,d)...)) dipakai StreamWish/Filelions/Vidhide dll */
    private fun unpackAll(js: String): String {
        val sb = StringBuilder()
        for (m in packedRe.findAll(js)) {
            val payload = m.groupValues[1].replace("\\'", "'").replace("\\\\", "\\")
            val radix = m.groupValues[2].toIntOrNull() ?: continue
            val count = m.groupValues[3].toIntOrNull() ?: continue
            if (radix < 2 || radix > 62 || count > 100_000) continue
            val words = m.groupValues[4].split("|")
            val dict = HashMap<String, String>()
            for (i in 0 until count) {
                val k = toBase(i, radix)
                dict[k] = words.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: k
            }
            sb.append(Regex("\\b\\w+\\b").replace(payload) { dict[it.value] ?: it.value }).append('\n')
        }
        return sb.toString()
    }

    private fun toBase(n: Int, radix: Int): String {
        val head = if (n < radix) "" else toBase(n / radix, radix)
        val r = n % radix
        return head + (if (r > 35) (r + 29).toChar().toString() else Integer.toString(r, 36))
    }
}
