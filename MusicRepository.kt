package com.lexiaa.music

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val thumb: String?,
    val durationSec: Long
) {
    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setArtworkUri(thumb?.let { Uri.parse(it) })
                .build()
        )
        .build()
}

/**
 * Satu-satunya tempat yang bicara ke YouTube Music (nanti jadi "adapter").
 * URL stream sifatnya sementara, jadi selalu diminta ulang lewat streamUrl().
 */
object MusicRepository {
    private val idRegex = Regex("[?&]v=([\\w-]{11})")
    private val cache = ConcurrentHashMap<String, Pair<String, Long>>()
    private const val CACHE_MS = 20 * 60 * 1000L

    fun init() {
        NewPipe.init(NewPipeDownloader(), Localization("id", "ID"))
    }

    suspend fun search(query: String): List<Song> = withContext(Dispatchers.IO) {
        val extractor = ServiceList.YouTube.getSearchExtractor(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
            ""
        )
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { item ->
                val id = idRegex.find(item.url)?.groupValues?.get(1) ?: return@mapNotNull null
                Song(
                    id = id,
                    title = item.name ?: "Tanpa judul",
                    artist = item.uploaderName ?: "Artis tidak diketahui",
                    thumb = item.thumbnails.lastOrNull()?.url,
                    durationSec = item.duration
                )
            }
            .distinctBy { it.id }
    }

    /** Blocking. Dipanggil dari thread loading ExoPlayer (bukan main thread). */
    fun streamUrl(id: String): String {
        val now = System.currentTimeMillis()
        cache[id]?.let { (url, at) -> if (now - at < CACHE_MS) return url }
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
        val stream = info.audioStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            .maxByOrNull { it.averageBitrate }
            ?: throw IOException("Stream audio tidak ditemukan")
        val url = stream.content
        cache[id] = url to now
        return url
    }
}
