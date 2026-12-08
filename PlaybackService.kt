package com.lexiaa.music

import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException

/**
 * Service pemutar. Jalan di latar belakang, ngasih notifikasi media + kontrol layar kunci otomatis
 * (MediaSessionService). Link audio YouTube baru diambil pas lagu mau diputar (lazy), bukan pas
 * antrean dibuat, jadi antrean panjang tetap ringan dan link nggak kedaluwarsa.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)

        val resolving = ResolvingDataSource.Factory(http, ResolvingDataSource.Resolver { spec ->
            val id = spec.uri.getQueryParameter("v")
            if (spec.uri.host?.endsWith("youtube.com") == true && id != null) {
                val real = try { Yt.streamUrl(id) } catch (e: IOException) { throw e }
                spec.withUri(Uri.parse(real))
            } else spec
        })

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        session = MediaSession.Builder(this, player).setCallback(Callback()).build()
    }

    // Item dari UI datang tanpa URI; kita bangun ulang dari mediaId (= videoId)
    private class Callback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val fixed = mediaItems.map {
                it.buildUpon().setUri("https://music.youtube.com/watch?v=${it.mediaId}").build()
            }.toMutableList()
            return Futures.immediateFuture(fixed)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
