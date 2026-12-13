package com.lexiaa.music

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.common.util.concurrent.ListenableFuture

/** Penanda di URI: layanan pemutar tahu ini video YouTube biasa (ambil stream gambar+suara), bukan audio YT Music */
const val VIDEO_FLAG = "lexv"

fun Song.toItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri(if (video) "https://www.youtube.com/watch?v=$id&$VIDEO_FLAG=1" else "https://music.youtube.com/watch?v=$id")
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setArtworkUri(artUrl?.let { Uri.parse(it) })
            .setExtras(Bundle().apply { putInt("dur", durationSec); putBoolean("vid", video) })
            .build()
    ).build()

fun MediaItem.toSong() = Song(
    title = mediaMetadata.title?.toString() ?: "",
    artist = mediaMetadata.artist?.toString() ?: "",
    id = mediaId,
    artUrl = mediaMetadata.artworkUri?.toString(),
    durationSec = mediaMetadata.extras?.getInt("dur") ?: 0,
    video = mediaMetadata.extras?.getBoolean("vid") ?: false
)

const val KEY_SPEED = "play_speed"

fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Penghubung UI <-> PlaybackService. Semua state pemutar (judul, posisi, antrean, dll) hidup di sini. */
class PlayerController(private val ctx: Context, private val store: Store) {
    var player by mutableStateOf<Player?>(null); private set
    var current by mutableStateOf<Song?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var buffering by mutableStateOf(false); private set
    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    var queue by mutableStateOf<List<Song>>(emptyList()); private set
    var queueIndex by mutableIntStateOf(0); private set
    var speed by mutableFloatStateOf(1f); private set
    var videoH by mutableIntStateOf(videoHeight(ctx)); private set

    var style by mutableStateOf(SoundStyle.entries.getOrElse(ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_STYLE, 0)) { SoundStyle.NORMAL }); private set

    fun changeStyle(s: SoundStyle) {
        style = s; SoundFx.style = s; speed = s.speed
        player?.playbackParameters = androidx.media3.common.PlaybackParameters(s.speed, s.pitch)
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putInt(KEY_STYLE, s.ordinal).putFloat(KEY_SPEED, s.speed).apply()
    }

    private var future: ListenableFuture<MediaController>? = null
    private var lastStarted: String? = null
    private var videoRepeat = false // repeat-satu yang dinyalain dari menu video

    private val listener = object : Player.Listener {
        override fun onEvents(p: Player, events: Player.Events) {
            sync(p)
            maybeRefill(p)
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                current?.let {
                    if (it.id != lastStarted) {
                        lastStarted = it.id
                        // video YouTube punya riwayat sendiri (terpisah dari riwayat & statistik lagu)
                        if (it.video) YtTube.addHistory(ctx, it) else { store.addHistory(it); store.onSongPlayed(it.id) }
                    }
                }
                Room.onTransition() // dengarkan bersama: host mengabarkan lagu yang berganti sendiri
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            toast("Yah, gagal muter: ${describe(error)}", long = true)
            player?.let { if (it.hasNextMediaItem()) { it.seekToNextMediaItem(); it.prepare(); it.play() } }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var fillSeed: String? = null
    private var filling = false
    private var lastAttempt = 0L

    /** Antrean tinggal <=2 lagu: isi otomatis pakai Smart Queue (Balanced) berdasarkan lagu yang sedang diputar */
    private fun maybeRefill(p: Player) {
        val cur = current ?: return
        if (Room.inRoom) return // di room, antrean diatur host (bukan Smart Queue)
        if (cur.video) return // antrean video diisi video terkait (appendVideos), bukan Smart Queue lagu
        if (p.repeatMode != Player.REPEAT_MODE_OFF || p.mediaItemCount == 0) return
        val ahead = p.mediaItemCount - p.currentMediaItemIndex - 1
        if (ahead > 2 || filling || fillSeed == cur.id) return
        val now = System.currentTimeMillis()
        if (now - lastAttempt < 15_000) return
        filling = true; fillSeed = cur.id; lastAttempt = now
        scope.launch {
            try {
                val exclude = queue.map { it.id }.toSet()
                val recs = withContext(Dispatchers.IO) {
                    runCatching { SmartQueue.build(cur, store, exclude) }.getOrDefault(emptyList())
                }
                val pl = player
                if (pl != null) {
                    if (recs.isEmpty()) fillSeed = null
                    else if (queue.any { it.id == cur.id }) {
                        val have = queue.map { it.id }.toSet()
                        pl.addMediaItems(recs.filter { it.id !in have }.map { it.toItem() })
                    }
                }
            } finally { filling = false }
        }
    }

    fun connect() {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token).buildAsync()
        future = f
        f.addListener({
            try {
                val p = f.get()
                player = p
                // Service pemutar bisa masih hidup dari sesi lalu (repeat sisa Mode Game dll). Kalau lagi nggak muter apa-apa, mulai dari repeat mati.
                if (!p.isPlaying && p.repeatMode != Player.REPEAT_MODE_OFF) p.repeatMode = Player.REPEAT_MODE_OFF
                if (!p.isPlaying) ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(GameMode.KEY_REPEAT, false).apply()
                p.addListener(listener)
                // kecepatan putar yang terakhir lu pilih
                val saved = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getFloat(KEY_SPEED, 1f)
                p.playbackParameters = androidx.media3.common.PlaybackParameters(saved, style.pitch)
                sync(p)
            } catch (e: Exception) { toast("Pemutarnya gagal nyambung, coba buka ulang appnya") }
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun release() {
        future?.let { MediaController.releaseFuture(it) }
        future = null
        player = null
    }

    private fun sync(p: Player) {
        isPlaying = p.playWhenReady && p.playbackState != Player.STATE_IDLE && p.playbackState != Player.STATE_ENDED
        buffering = p.playbackState == Player.STATE_BUFFERING
        shuffle = p.shuffleModeEnabled
        repeat = p.repeatMode
        speed = p.playbackParameters.speed
        current = p.currentMediaItem?.toSong()
        queue = List(p.mediaItemCount) { p.getMediaItemAt(it).toSong() }
        queueIndex = p.currentMediaItemIndex
        durationMs = if (p.duration > 0) p.duration else (current?.durationSec ?: 0) * 1000L
    }

    fun tick() { player?.let { positionMs = it.currentPosition; if (it.duration > 0) durationMs = it.duration } }

    private fun toast(msg: String, long: Boolean = false) =
        Toast.makeText(ctx, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    /** Cari penyebab asli error (kode HTTP atau pesan dari extractor) biar gampang dilacak */
    private fun describe(e: PlaybackException): String {
        var c: Throwable? = e
        var last: String? = null
        var depth = 0
        while (c != null && depth++ < 10) {
            if (c is HttpDataSource.InvalidResponseCodeException) return "HTTP ${c.responseCode}"
            c.message?.let { last = it }
            c = c.cause
        }
        return (last ?: e.errorCodeName).take(140)
    }

    // ---- kontrol ----
    fun playList(songs: List<Song>, start: Int) {
        val p = player ?: return toast("Pemutarnya belum siap, coba lagi bentar")
        if (!Room.allowChange()) return
        val list = songs.filter { it.id.isNotEmpty() }
        if (list.isEmpty()) return
        val idx = songs.getOrNull(start)?.let { s -> list.indexOfFirst { it.id == s.id } }?.coerceAtLeast(0) ?: 0
        fillSeed = null; lastAttempt = 0L
        // kalau repeat itu sisa dari Mode Game (bukan lu yang nyalain), matiin biar lagu nggak muter terus
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(GameMode.KEY_REPEAT, false)) {
            p.repeatMode = Player.REPEAT_MODE_OFF
            prefs.edit().putBoolean(GameMode.KEY_REPEAT, false).apply()
        }
        if (videoRepeat) { videoRepeat = false; p.repeatMode = Player.REPEAT_MODE_OFF }
        p.setMediaItems(list.map { it.toItem() }, idx, 0L)
        p.prepare()
        p.play()
        Room.onLocalChange(true)
    }

    /** Dengarkan bersama: pasang antrean + posisi dari room (tanpa lewat pengecekan izin & tanpa dikabarkan balik) */
    fun applyRoom(songs: List<Song>, idx: Int, posMs: Long, playing: Boolean) {
        val p = player ?: return
        val list = songs.filter { it.id.isNotEmpty() }
        if (list.isEmpty()) return
        fillSeed = null; lastAttempt = 0L; videoRepeat = false
        p.repeatMode = Player.REPEAT_MODE_OFF
        p.shuffleModeEnabled = false
        p.setMediaItems(list.map { it.toItem() }, idx.coerceIn(0, list.lastIndex), posMs.coerceAtLeast(0L))
        p.prepare()
        p.playWhenReady = playing
    }

    /** Putar satu video YouTube (menu YouTube). Antreannya diisi video terkait lewat appendVideos. */
    fun playVideo(song: Song) {
        val p = player ?: return toast("Pemutarnya belum siap, coba lagi bentar")
        if (song.id.isEmpty()) return
        if (!Room.allowChange()) return
        fillSeed = null; lastAttempt = 0L
        videoRepeat = false
        p.repeatMode = Player.REPEAT_MODE_OFF
        p.setMediaItems(listOf(song.copy(video = true).toItem()), 0, 0L)
        p.prepare()
        p.play()
        Room.onLocalChange(true)
    }

    /** Tambah video terkait ke belakang antrean (autoplay), hanya kalau video itu masih yang diputar */
    fun appendVideos(afterId: String, vids: List<Song>) {
        val p = player ?: return
        if (current?.id != afterId) return
        val have = queue.map { it.id }.toSet()
        val add = vids.filter { it.id.isNotEmpty() && it.id !in have }.map { it.copy(video = true).toItem() }
        if (add.isNotEmpty()) p.addMediaItems(add)
    }

    /** Ganti kualitas video (tinggi px). Video yang lagi jalan dimuat ulang dari posisi yang sama. */
    fun changeVideoQuality(h: Int) {
        if (h !in VideoHeights) return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putInt(KEY_VIDEO_H, h).apply()
        videoH = h
        val p = player ?: return
        val cur = current?.takeIf { it.video } ?: return
        val i = p.currentMediaItemIndex
        val pos = p.currentPosition
        val wasPlaying = p.playWhenReady
        p.replaceMediaItem(i, cur.copy(video = true).toItem())
        p.seekTo(i, pos)
        p.prepare()
        p.playWhenReady = wasPlaying
    }

    /** Ulangi video terus-terusan (true) atau balik normal (false) */
    fun setRepeatOne(on: Boolean) {
        if (!Room.allowChange()) return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(GameMode.KEY_REPEAT, false).apply()
        videoRepeat = on
        player?.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (Room.inRoom) Room.onLocalChange(false, withMode = true) // di room: ulangi ikut ke semua anggota
    }

    /** Watch Party / Dengerin Bareng: kecepatan dan ulangi video ikut status room (biar posisi semua anggota tetap nyambung) */
    fun applyRoomMode(spd: Float, repeatOne: Boolean) {
        val p = player ?: return
        if (kotlin.math.abs(p.playbackParameters.speed - spd) > 0.01f) p.playbackParameters = p.playbackParameters.withSpeed(spd)
        videoRepeat = repeatOne
        val m = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (p.repeatMode != m) p.repeatMode = m
    }

    /** Keluar dari room: balik ke kecepatan pilihan pribadi, ulangi mati */
    fun restoreLocalPlayback() {
        val p = player ?: return
        videoRepeat = false
        p.repeatMode = Player.REPEAT_MODE_OFF
        val saved = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getFloat(KEY_SPEED, 1f)
        p.playbackParameters = androidx.media3.common.PlaybackParameters(saved, style.pitch)
    }

    /** Nyalain/matiin gambar video. Dimatikan saat app di latar atau layar mati: suara lanjut, data & baterai hemat. */
    fun setVideoEnabled(on: Boolean) {
        val p = player ?: return
        runCatching {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, !on).build()
        }
    }

    /** Putar satu lagu; sisa antrean diisi otomatis (Smart Queue) */
    fun play(song: Song) = playList(listOf(song), 0)

    fun toggle() {
        player?.let { if (it.playWhenReady && it.playbackState != Player.STATE_ENDED) it.pause() else { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }
        Room.onLocalChange(false) // di room: cuma host / anggota yang diizinkan yang benar-benar mengabarkan
    }
    fun next() {
        if (!Room.allowChange()) return
        current?.let { if (positionMs < 30_000) store.addSkip(it) } // dilewati cepat = kurang disuka
        player?.seekToNext()
        Room.onLocalChange(false)
    }
    fun previous() { if (!Room.allowChange()) return; player?.seekToPrevious(); Room.onLocalChange(false) } // >3 dtk: ulang lagu; <3 dtk: lagu sebelumnya
    fun seekTo(ms: Long) { if (!Room.allowChange()) return; player?.seekTo(ms); positionMs = ms; Room.onLocalChange(false) }
    fun toggleShuffle() {
        if (Room.inRoom) return toast(tx("Acak nggak tersedia saat di room"))
        player?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }
    fun cycleRepeat() {
        if (Room.inRoom) return toast(tx("Ulang nggak tersedia saat di room"))
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(GameMode.KEY_REPEAT, false).apply()
        player?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    /** Kecepatan putar (0.5x - 2x), pitch tetap normal. Disimpan biar kebawa terus. */
    fun changeSpeed(s: Float) {
        if (!Room.allowChange()) return
        player?.setPlaybackSpeed(s)
        speed = s
        // di room: kecepatan dikabarkan ke semua anggota dan nggak disimpan sebagai pilihan pribadi
        if (Room.inRoom) Room.onLocalChange(false, withMode = true)
        else ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putFloat(KEY_SPEED, s).apply()
    }

    // ---- antrean ----
    fun skipTo(index: Int) { if (!Room.allowChange()) return; player?.let { it.seekTo(index, 0L); it.prepare(); it.play() }; Room.onLocalChange(false) }
    fun removeFromQueue(index: Int) { if (!Room.allowChange()) return; player?.removeMediaItem(index); Room.onLocalChange(true) }
    fun addToQueue(song: Song) {
        val p = player ?: return
        if (p.mediaItemCount == 0) { playList(listOf(song), 0); return }
        if (!Room.allowChange()) return
        p.addMediaItem(song.toItem())
        toast(tx("Udah masuk antrean"))
        Room.onLocalChange(true)
    }
    fun playNext(song: Song) {
        val p = player ?: return
        if (p.mediaItemCount == 0) { playList(listOf(song), 0); return }
        if (!Room.allowChange()) return
        p.addMediaItem(p.currentMediaItemIndex + 1, song.toItem())
        toast(tx("Bakal muter abis ini"))
        Room.onLocalChange(true)
    }
    fun showMessage(msg: String) = toast(msg)
}
