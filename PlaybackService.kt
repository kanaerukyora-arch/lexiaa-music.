package com.lexiaa.music

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Service pemutar. Jalan di latar belakang, ngasih notifikasi media + kontrol layar kunci otomatis
 * (MediaSessionService). Link audio YouTube baru diambil pas lagu mau diputar (lazy), bukan pas
 * antrean dibuat, jadi antrean panjang tetap ringan dan link nggak kedaluwarsa.
 */
@OptIn(UnstableApi::class)
private const val IOS_UA = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
private const val ANDROID_UA = "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
private const val VR_UA = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

const val PREFS_NAME = "lexiaa"
const val KEY_AUDIO_MODE = "audio_mode" // 0 = otomatis, 1 = hemat, 2 = tinggi
private const val CACHE_BYTES = 300L * 1024 * 1024

/** true = pakai audio hemat kuota. Otomatis: hemat kalau lagi pakai data seluler / jaringan berkuota. */
fun useSaver(ctx: Context): Boolean {
    val mode = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_AUDIO_MODE, 0)
    return when (mode) {
        1 -> true
        2 -> false
        else -> try {
            (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
        } catch (e: Exception) { false }
    }
}

private val cacheLock = Any()
private var audioCacheInstance: SimpleCache? = null

/** Cache audio di disk (maks 300 MB, yang paling lama gak diputar dibuang duluan). Satu instance untuk seluruh proses. */
@OptIn(UnstableApi::class)
private fun getAudioCache(ctx: Context): SimpleCache = synchronized(cacheLock) {
    audioCacheInstance ?: SimpleCache(
        File(ctx.cacheDir, "audio"), LeastRecentlyUsedCacheEvictor(CACHE_BYTES), StandaloneDatabaseProvider(ctx)
    ).also { audioCacheInstance = it }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var exo: ExoPlayer? = null
    private val musicAttrs = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

    // Mode Game: musik jangan rebutan audio focus dengan suara game
    private val mixListener = SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
        if (key == GameMode.KEY_MIX) exo?.setAudioAttributes(musicAttrs, !sp.getBoolean(GameMode.KEY_MIX, false))
    }

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)

        val appCtx = applicationContext
        val resolving = ResolvingDataSource.Factory(http, ResolvingDataSource.Resolver { spec ->
            val id = spec.uri.getQueryParameter("v")
            if (spec.uri.host?.endsWith("youtube.com") == true && id != null) {
                prepare(spec, Uri.parse(Yt.streamUrl(id, useSaver(appCtx))))
            } else spec
        })

        // Cache di luar resolver: kunci cache = id lagu + tingkat kualitas (bukan URL YouTube yang berubah-ubah)
        val cached = CacheDataSource.Factory()
            .setCache(getAudioCache(appCtx))
            .setUpstreamDataSourceFactory(resolving)
            .setCacheKeyFactory { spec ->
                "${spec.uri.getQueryParameter("v") ?: spec.uri}:${if (useSaver(appCtx)) "s" else "h"}"
            }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(cached))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        exo = player
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(mixListener)
        session = MediaSession.Builder(this, player).setCallback(Callback()).build()
    }

    /**
     * Klien YouTube beda-beda syaratnya. Link dari klien iOS/Android harus pakai User-Agent klien itu
     * dan minta rentang byte lewat parameter URL (bukan header Range), kalau tidak ditolak (HTTP 403).
     */
    private fun prepare(spec: DataSpec, u: Uri): DataSpec {
        val c = u.getQueryParameter("c") ?: ""
        val ua = when {
            c.startsWith("IOS") -> IOS_UA
            c == "ANDROID_VR" -> VR_UA
            c.startsWith("ANDROID") -> ANDROID_UA
            else -> UA
        }
        val headers = mapOf("User-Agent" to ua)
        val clen = u.getQueryParameter("clen")?.toLongOrNull()
        val mobile = c.startsWith("IOS") || c.startsWith("ANDROID")
        if (mobile && clen != null && u.getQueryParameter("range") == null) {
            val ranged = u.buildUpon().appendQueryParameter("range", "${spec.position}-${clen - 1}").build()
            return spec.buildUpon().setUri(ranged).setPosition(0).setLength(C.LENGTH_UNSET.toLong())
                .setHttpRequestHeaders(headers).build()
        }
        return spec.withUri(u).withAdditionalHeaders(headers)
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
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(mixListener)
        exo = null
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
