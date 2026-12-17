package com.lexiaa.music

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

private const val IOS_UA = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
private const val ANDROID_UA = "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
private const val VR_UA = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

/**
 * Klien YouTube beda-beda syaratnya. Link dari klien iOS/Android harus pakai User-Agent klien itu
 * dan minta rentang byte lewat parameter URL (bukan header Range), kalau tidak ditolak (HTTP 403).
 * Dipakai bareng oleh pemutar (streaming) dan pengunduh.
 */
@OptIn(UnstableApi::class)
fun ytPrepareSpec(spec: DataSpec, u: Uri): DataSpec {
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

const val ACTION_LIKE = "com.lexiaa.music.LIKE"

const val PREFS_NAME = "lexiaa"
const val KEY_AUDIO_MODE = "audio_quality" // performa LAGU: 0 = hemat data, 1 = standar (bawaan), 2 = tinggi
const val KEY_VIDEO_H = "video_height"      // kualitas VIDEO YouTube (tinggi px)
val VideoHeights = listOf(240, 360, 480, 720, 1080)
const val KEY_APP_PERF = "app_perf"         // performa APLIKASI: 0 = rendah, 1 = standar (bawaan), 2 = tinggi
private const val CACHE_BYTES = 300L * 1024 * 1024

/** Kalau link YouTube ditolak, buang link lama, ambil yang baru, lalu coba lagi (maks 3x). */
@OptIn(UnstableApi::class)
private class RetryDataSource(private val factory: androidx.media3.datasource.DataSource.Factory) : androidx.media3.datasource.DataSource {
    private val listeners = ArrayList<androidx.media3.datasource.TransferListener>()
    private var current: androidx.media3.datasource.DataSource? = null

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
        listeners.add(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        var attempt = 0
        while (true) {
            val source = factory.createDataSource()
            listeners.forEach { source.addTransferListener(it) }
            try {
                val length = source.open(dataSpec)
                current = source
                return length
            } catch (e: androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                runCatching { source.close() }
                val id = dataSpec.uri.getQueryParameter("v")
                if (id == null || e.responseCode !in listOf(403, 404, 410) || ++attempt >= 3) throw e
                Yt.forget(id)
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current!!.read(buffer, offset, length)
    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
    override fun close() {
        try { current?.close() } finally { current = null }
    }
}

/** Kualitas audio pilihan user (manual): 0 hemat, 1 standar, 2 tinggi. Belum diatur = standar, di Wi-Fi maupun data. */
fun audioQuality(ctx: Context): Int =
    ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_AUDIO_MODE, 1).coerceIn(0, 2)

/** Kualitas video pilihan user: 240/360/480/720/1080. Belum diatur = 720p. */
fun videoHeight(ctx: Context): Int =
    ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_VIDEO_H, 720).let { if (it in VideoHeights) it else 720 }

private val cacheLock = Any()
private var audioCacheInstance: SimpleCache? = null

/** Cache audio di disk (maks 300 MB, yang paling lama gak diputar dibuang duluan). Satu instance untuk seluruh proses. */
@OptIn(UnstableApi::class)
private fun getAudioCache(ctx: Context): SimpleCache = synchronized(cacheLock) {
    audioCacheInstance ?: SimpleCache(
        File(ctx.cacheDir, "audio"), LeastRecentlyUsedCacheEvictor(CACHE_BYTES), StandaloneDatabaseProvider(ctx)
    ).also { audioCacheInstance = it }
}

/** Ukuran cache audio saat ini (byte) */
@OptIn(UnstableApi::class)
fun audioCacheBytes(ctx: Context): Long = runCatching { getAudioCache(ctx.applicationContext).cacheSpace }.getOrDefault(0L)

/** Hapus semua cache audio (lagu unduhan offline tidak ikut terhapus) */
@OptIn(UnstableApi::class)
fun clearAudioCache(ctx: Context) {
    runCatching {
        val c = getAudioCache(ctx.applicationContext)
        c.keys.toList().forEach { k -> runCatching { c.removeResource(k) } }
    }
}

/** Video YouTube: gabungkan stream gambar + stream suara jadi satu (MergingMediaSource). Selain itu pakai pembuat bawaan. */
@OptIn(UnstableApi::class)
private class LexiaaSourceFactory(
    private val base: DefaultMediaSourceFactory,
    private val data: androidx.media3.datasource.DataSource.Factory
) : androidx.media3.exoplayer.source.MediaSource.Factory by base {
    override fun createMediaSource(mediaItem: MediaItem): androidx.media3.exoplayer.source.MediaSource {
        val u = mediaItem.localConfiguration?.uri
        if (u == null || u.getQueryParameter(VIDEO_FLAG) == null) return base.createMediaSource(mediaItem)
        val pf = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(data)
        fun part(p: String) = pf.createMediaSource(mediaItem.buildUpon().setUri(u.buildUpon().appendQueryParameter("part", p).build()).build())
        return androidx.media3.exoplayer.source.MergingMediaSource(part("video"), part("audio"))
    }
}

/**
 * Service pemutar. Jalan di latar belakang, ngasih notifikasi media + kontrol layar kunci otomatis
 * (MediaSessionService). Link audio YouTube baru diambil pas lagu mau diputar (lazy), bukan pas
 * antrean dibuat, jadi antrean panjang tetap ringan dan link nggak kedaluwarsa.
 */
@OptIn(UnstableApi::class)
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
                // video YouTube = 2 bagian digabung pemutar: part=video (gambar) + part=audio (suara)
                if (spec.uri.getQueryParameter(VIDEO_FLAG) != null && spec.uri.getQueryParameter("part") != "audio")
                    prepare(spec, Uri.parse(Yt.videoUrl(id, videoHeight(appCtx))))
                else prepare(spec, Uri.parse(Yt.streamUrl(id, audioQuality(appCtx))))
            } else spec
        })

        // Cache di luar resolver: kunci cache = id lagu + tingkat kualitas (bukan URL YouTube yang berubah-ubah)
        val cached = CacheDataSource.Factory()
            .setCache(getAudioCache(appCtx))
            .setUpstreamDataSourceFactory(androidx.media3.datasource.DataSource.Factory { RetryDataSource(resolving) })
            .setCacheKeyFactory { spec ->
                val vid = spec.uri.getQueryParameter("v") ?: spec.uri.toString()
                if (spec.uri.getQueryParameter(VIDEO_FLAG) != null) {
                    val part = spec.uri.getQueryParameter("part")
                    // gambar: kunci ikut resolusi pilihan; suara: ikut kualitas audio
                    "$vid:v$part:" + (if (part == "video") videoHeight(appCtx) else audioQuality(appCtx))
                } else "$vid:${audioQuality(appCtx)}"
            }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        AudioFx.load(appCtx)
        SoundFx.style = SoundStyle.entries.getOrElse(getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_STYLE, 0)) { SoundStyle.NORMAL }
        val renderers = object : androidx.media3.exoplayer.DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
                BeatSink(androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf<androidx.media3.common.audio.AudioProcessor>(SoundFxProcessor(), AudioFxProcessor())).build())
        }
        val dataFactory = DefaultDataSource.Factory(appCtx, cached)
        val player = ExoPlayer.Builder(this, renderers)
            // lagu yang sudah diunduh dibaca langsung dari file (scheme file://), sisanya lewat cache + stream
            .setMediaSourceFactory(LexiaaSourceFactory(DefaultMediaSourceFactory(dataFactory), dataFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), true
            )
            // mulai putar lebih cepat (1,5 dtk data cukup) + buffer lebih lega biar video nggak gampang muter
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(30_000, 60_000, 1_500, 4_000)
                    .build()
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        exo = player
        Resume.restore(appCtx, player)
        // simpan tiap ganti lagu/pause/geser, plus tiap 5 detik selama muter
        val saver = android.os.Handler(player.applicationLooper)
        val save = object : Runnable {
            override fun run() {
                if (exo == null) return
                if (player.isPlaying) Resume.save(appCtx, player)
                saver.postDelayed(this, 5000)
            }
        }
        saver.post(save)
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onEvents(p: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) = Resume.save(appCtx, p)
        })
        SleepTimer.onFire = { player.pause() }
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(mixListener)
        session = MediaSession.Builder(this, player).setCallback(Callback(appCtx) { refreshLike() }).build()

        // Notifikasi pemutar: logo Lexiaa sebagai ikon kecil + tulisan "Lexiaa Music" di header
        val provider = LexiaaNotificationProvider(this)
        provider.setSmallIcon(R.drawable.ic_stat_lexiaa)
        setMediaNotificationProvider(provider)

        // Tombol love di notifikasi ikut berubah kalau lagu diganti / di-love dari dalam aplikasi
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refreshLike()
        })
        favListener = { refreshLike() }
        Store.get(appCtx).favListeners.add(favListener!!)
        refreshLike()
    }

    private var favListener: (() -> Unit)? = null

    private fun refreshLike() {
        val id = exo?.currentMediaItem?.mediaId.orEmpty()
        session?.setCustomLayout(likeLayout(Store.get(applicationContext).isFav(id)))
    }

    private fun prepare(spec: DataSpec, u: Uri): DataSpec = ytPrepareSpec(spec, u)

    // Item dari UI datang tanpa URI; kita bangun ulang dari mediaId (= videoId)
    private class Callback(private val ctx: Context, private val onLikeChanged: () -> Unit) : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(ACTION_LIKE, Bundle.EMPTY)).build()
            val id = session.player.currentMediaItem?.mediaId.orEmpty()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(cmds)
                .setCustomLayout(likeLayout(Store.get(ctx).isFav(id)))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand, args: Bundle
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_LIKE) {
                session.player.currentMediaItem?.toSong()?.let { Store.get(ctx).toggleFav(it) }
                onLikeChanged()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val fixed = mediaItems.map {
                if (it.mediaMetadata.extras?.getBoolean("vid") == true) {
                    // video YouTube: selalu stream (nggak ada versi offline)
                    return@map it.buildUpon().setUri("https://www.youtube.com/watch?v=${it.mediaId}&$VIDEO_FLAG=1").build()
                }
                // sudah diunduh -> putar dari file offline di dalam aplikasi; kalau belum -> stream
                val local = Downloads.file(ctx, it.mediaId)
                val uri = if (local.exists() && local.length() > 0) Uri.fromFile(local).toString()
                else "https://music.youtube.com/watch?v=${it.mediaId}"
                it.buildUpon().setUri(uri).build()
            }.toMutableList()
            return Futures.immediateFuture(fixed)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p != null) Resume.save(applicationContext, p)
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        favListener?.let { Store.get(applicationContext).favListeners.remove(it) }
        favListener = null
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(mixListener)
        SleepTimer.cancel(); SleepTimer.onFire = null
        exo = null
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

/** Tombol love di notifikasi pemutar (ikon terisi = sudah disukai) */
private fun likeLayout(liked: Boolean): ImmutableList<CommandButton> = ImmutableList.of(
    CommandButton.Builder()
        .setDisplayName(if (liked) "Batal suka" else "Suka")
        .setIconResId(if (liked) R.drawable.ic_like else R.drawable.ic_like_off)
        .setSessionCommand(SessionCommand(ACTION_LIKE, Bundle.EMPTY))
        .build()
)

/** Notifikasi bawaan media3 + teks "Lexiaa Music" di header notifikasi */
@OptIn(UnstableApi::class)
private class LexiaaNotificationProvider(ctx: Context) : DefaultMediaNotificationProvider(ctx) {
    override fun addNotificationActions(
        mediaSession: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        builder: NotificationCompat.Builder,
        actionFactory: MediaNotification.ActionFactory
    ): IntArray {
        builder.setSubText("Lexiaa Music")
        return super.addNotificationActions(mediaSession, mediaButtons, builder, actionFactory)
    }
}
