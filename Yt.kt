package com.lexiaa.music

import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

data class ArtistInfo(val name: String, val thumb: String?, val subs: Long = -1L, val url: String = "")
data class AlbumInfo(val title: String, val artist: String, val thumb: String?, val url: String)

/** Jembatan HTTP buat NewPipeExtractor */
class AppDownloader : Downloader() {
    private val client = OkHttpClient.Builder()
        .readTimeout(30, TimeUnit.SECONDS)
        .connectTimeout(20, TimeUnit.SECONDS)
        .build()

    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val data = request.dataToSend()
        val body = when {
            data != null -> data.toRequestBody()
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody()
            else -> null
        }
        val b = okhttp3.Request.Builder().method(method, body).url(request.url()).header("User-Agent", UA)
        request.headers().forEach { (k, vs) ->
            b.removeHeader(k)
            vs.forEach { b.addHeader(k, it) }
        }
        client.newCall(b.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("reCaptcha diminta", request.url())
            return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
        }
    }
}

/** Semua urusan YouTube Music: cari + ambil URL audio. Fungsi di sini BLOCKING, panggil dari thread IO. */
object Yt {
    private var inited = false
    private val cache = ConcurrentHashMap<String, Pair<String, Long>>()
    private val infoCache = ConcurrentHashMap<String, Pair<StreamInfo, Long>>()

    /** Buang link tersimpan punya satu video, dipakai kalau linknya ditolak (HTTP 403/404/410). */
    fun forget(id: String) {
        cache.keys.removeAll { it.startsWith("$id:") }
        infoCache.remove(id)
    }

    /** Nyalain NewPipeExtractor sekali aja (aman dipanggil berkali-kali dari thread mana pun). */
    @Synchronized
    fun ensureInit() {
        if (inited) return
        NewPipe.init(AppDownloader(), Localization("id", "ID"), ContentCountry("ID"))
        inited = true
    }

    private val infoLocks = ConcurrentHashMap<String, Any>()

    private fun freshInfo(id: String): StreamInfo? =
        infoCache[id]?.takeIf { System.currentTimeMillis() - it.second < 10 * 60 * 1000L }?.first

    /**
     * Info lengkap satu video (judul, deskripsi, video terkait, stream). Di-cache 10 menit. BLOCKING.
     * Satu video cuma diambil SEKALI walau diminta barengan (stream gambar, stream suara, halaman detail).
     * Dulu ketiganya jalan paralel dan masing-masing ngambil sendiri -> awal video lama / muter terus.
     */
    fun info(id: String): StreamInfo {
        freshInfo(id)?.let { return it }
        synchronized(infoLocks.getOrPut(id) { Any() }) {
            freshInfo(id)?.let { return it }
            ensureInit()
            val i = try { StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id") }
            catch (e: IOException) { throw e }
            catch (e: Exception) { throw IOException("Gagal ngambil video: ${e.message}", e) }
            if (infoCache.size > 30) infoCache.clear()
            infoCache[id] = i to System.currentTimeMillis()
            return i
        }
    }

    /**
     * URL bagian GAMBAR video (tanpa suara). Suaranya diambil terpisah lewat streamUrl lalu digabung pemutar
     * (cara yang sama dipakai NewPipe / PureTube).
     * height = kualitas pilihan user (240/360/480/720/1080). Diambil resolusi tertinggi yang <= height;
     * kalau video itu nggak punya yang sekecil itu, diambil yang terkecil. Utamakan H.264/MP4 (paling kompatibel).
     * Di-cache 90 menit.
     */
    fun videoUrl(id: String, height: Int = 720): String {
        val key = "$id:v$height"
        val hit = cache[key]
        if (hit != null && System.currentTimeMillis() - hit.second < 90 * 60 * 1000L) return hit.first
        val i = info(id)
        fun ok(s: org.schabi.newpipe.extractor.stream.VideoStream) = s.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && s.isUrl
        fun pick(list: List<org.schabi.newpipe.extractor.stream.VideoStream>): org.schabi.newpipe.extractor.stream.VideoStream? {
            if (list.isEmpty()) return null
            val pool = list.filter { it.height in 1..height }
            if (pool.isEmpty()) return list.minByOrNull { it.height }
            val top = pool.maxOf { it.height }
            val atTop = pool.filter { it.height == top }
            return atTop.firstOrNull { it.format == org.schabi.newpipe.extractor.MediaFormat.MPEG_4 } ?: atTop.first()
        }
        val best = pick(i.videoOnlyStreams.filter { ok(it) })
            ?: pick(i.videoStreams.filter { !it.isVideoOnly && ok(it) })
        val url = best?.content ?: throw IOException("Video ini nggak punya stream yang bisa diputar")
        cache[key] = url to System.currentTimeMillis()
        return url
    }

    fun search(query: String): List<Song> {
        ensureInit()
        val yt = ServiceList.YouTube
        val handler = yt.searchQHFactory.fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "")
        val ex = yt.getSearchExtractor(handler)
        ex.fetchPage()
        return ex.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toSong() }
    }

    /** "Radio" YouTube untuk satu lagu: daftar lagu mirip (genre/era/suasana) */
    fun mix(id: String): List<Song> {
        ensureInit()
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id&list=RD$id")
        return info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { it.toSong() }
    }

    private fun StreamInfoItem.toSong(): Song? {
        val id = Uri.parse(url).getQueryParameter("v") ?: return null
        val art = thumbnails.lastOrNull()?.url?.let { Regex("=w\\d+-h\\d+.*$").replace(it, "=w544-h544") }
        return Song(
            title = name,
            artist = (uploaderName ?: "").removeSuffix(" - Topic"),
            id = id,
            artUrl = art,
            durationSec = duration.toInt().coerceAtLeast(0)
        )
    }

    // ---------- Artis, album, video (halaman artis ala YT Music) ----------

    private val thumbCache = ConcurrentHashMap<String, String>()

    private fun bigger(u: String): String =
        u.replace(Regex("=s\\d+"), "=s544").replace(Regex("=w\\d+-h\\d+"), "=w544-h544")

    private fun musicSearch(query: String, filter: String): List<org.schabi.newpipe.extractor.InfoItem> {
        ensureInit()
        val yt = ServiceList.YouTube
        val handler = yt.searchQHFactory.fromQuery(query, listOf(filter), "")
        val ex = yt.getSearchExtractor(handler)
        ex.fetchPage()
        return ex.initialPage.items
    }

    fun searchArtists(query: String): List<ArtistInfo> =
        musicSearch(query, YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS)
            .filterIsInstance<ChannelInfoItem>()
            .map { ArtistInfo(it.name, it.thumbnails.lastOrNull()?.url?.let { u -> bigger(u) }, it.subscriberCount, it.url) }

    fun searchAlbums(query: String): List<AlbumInfo> =
        musicSearch(query, YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS)
            .filterIsInstance<PlaylistInfoItem>()
            .map {
                AlbumInfo(
                    it.name, (it.uploaderName ?: "").removeSuffix(" - Topic"),
                    it.thumbnails.lastOrNull()?.url?.let { u -> bigger(u) }, it.url
                )
            }

    fun searchVideos(query: String): List<Song> =
        musicSearch(query, YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS)
            .filterIsInstance<StreamInfoItem>().mapNotNull { it.toSong() }

    /** Isi lagu satu album. Cover album dipakai buat semua lagunya biar seragam. */
    fun albumTracks(url: String, art: String?): List<Song> {
        ensureInit()
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, url)
        return info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { it.toSong() }
            .map { if (art != null) it.copy(artUrl = art) else it }
    }

    /** Artis-artis yang muncul di "radio" satu lagu = artis yang mirip */
    fun similarArtists(seedId: String, exclude: String): List<ArtistInfo> {
        val self = normArtist(exclude)
        return mix(seedId)
            .filter { it.artist.isNotBlank() && normArtist(it.artist) != self }
            .distinctBy { normArtist(it.artist) }
            .map { ArtistInfo(it.artist, it.artUrl) }
    }

    fun cachedArtistThumb(name: String): String? = thumbCache[normArtist(name)]

    /** Foto asli artis (di-cache di memori). BLOCKING. */
    fun artistThumb(name: String): String? {
        val k = normArtist(name)
        thumbCache[k]?.let { return it }
        val l = runCatching { searchArtists(name) }.getOrNull() ?: return null
        val t = (l.firstOrNull { normArtist(it.name) == k } ?: l.firstOrNull())?.thumb
        if (t != null) thumbCache[k] = t
        return t
    }

    /**
     * URL audio langsung (di-cache 90 menit karena link YouTube kedaluwarsa).
     * quality: 0 = hemat (stream paling kecil, sekitar 48 kbps), 1 = standar (paling dekat 128 kbps), 2 = tinggi (paling gede).
     */
    fun streamUrl(id: String, quality: Int = 1): String {
        val key = "$id:$quality"
        val hit = cache[key]
        if (hit != null && System.currentTimeMillis() - hit.second < 90 * 60 * 1000L) return hit.first
        ensureInit()
        try {
            val streams = info(id).audioStreams
                .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
            val known = streams.filter { it.averageBitrate > 0 }
            val picked = when (quality) {
                0 -> known.minByOrNull { it.averageBitrate }
                1 -> known.minByOrNull { Math.abs(it.averageBitrate - 128) }
                else -> known.maxByOrNull { it.averageBitrate }
            }
            val best = picked ?: streams.firstOrNull()
                ?: throw IOException("Nggak ada stream audio")
            val url = best.content
            cache[key] = url to System.currentTimeMillis()
            return url
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Gagal ngambil stream: ${e.message}", e)
        }
    }
}
