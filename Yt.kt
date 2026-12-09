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
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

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

    @Synchronized
    private fun ensureInit() {
        if (!inited) {
            NewPipe.init(AppDownloader(), Localization("id", "ID"), ContentCountry("ID"))
            inited = true
        }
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
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
            val streams = info.audioStreams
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
