package com.lexiaa.music

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Unduh lagu buat diputar offline DI DALAM aplikasi. File disimpan di folder privat aplikasi (filesDir/offline),
 * jadi nggak muncul di galeri / file manager / penyimpanan HP, dan ikut terhapus kalau aplikasi di-uninstall.
 */
object Downloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()

    fun file(ctx: Context, id: String): File =
        File(File(ctx.applicationContext.filesDir, "offline").apply { mkdirs() }, "$id.audio")

    fun isRunning(id: String) = jobs.containsKey(id)

    fun cancel(store: Store, id: String) {
        jobs.remove(id)?.cancel()
        store.dlProgress.remove(id)
    }

    fun start(ctx: Context, store: Store, song: Song) {
        val app = ctx.applicationContext
        if (song.id.isEmpty() || store.isDownloaded(song.id) || jobs.containsKey(song.id)) return
        if (store.wifiOnlyDl) {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            if (cm != null && cm.isActiveNetworkMetered) { toast(app, "Pengaturan: unduh cuma lewat Wi-Fi. Sambungin Wi-Fi dulu."); return }
        }
        store.dlProgress[song.id] = -1f
        toast(app, "Mengunduh \"${song.title}\"…")
        jobs[song.id] = scope.launch {
            val part = File(file(app, song.id).path + ".part")
            try {
                fetch(app, song, part) { p ->
                    // update UI di thread utama, jangan terlalu sering
                    val old = store.dlProgress[song.id] ?: -1f
                    if (p >= 0f && p - old >= 0.02f) scope.launch(Dispatchers.Main) { if (jobs.containsKey(song.id)) store.dlProgress[song.id] = p }
                }
                ensureActive()
                val target = file(app, song.id)
                target.delete()
                if (!part.renameTo(target)) throw IOException("Gagal nyimpen file")
                // lirik + terjemahan ikut disiapkan biar lengkap pas offline
                runCatching { Lyrics.translate(app, song, Lyrics.fetch(app, song)) }
                withContext(Dispatchers.Main) {
                    store.addDownload(song)
                    store.dlProgress.remove(song.id)
                    toast(app, "\"${song.title}\" siap diputar offline")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                part.delete()
                throw e
            } catch (e: Exception) {
                part.delete()
                withContext(Dispatchers.Main) {
                    store.dlProgress.remove(song.id)
                    toast(app, "Gagal mengunduh: ${(e.message ?: "koneksi putus").take(80)}")
                }
            } finally {
                jobs.remove(song.id)
            }
        }
    }

    private fun toast(ctx: Context, msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }

    @OptIn(UnstableApi::class)
    private fun fetch(ctx: Context, song: Song, out: File, onProgress: (Float) -> Unit) {
        var attempt = 0
        while (true) {
            try {
                return fetchOnce(ctx, song, out, onProgress)
            } catch (e: androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                if (e.responseCode !in listOf(403, 404, 410) || ++attempt >= 3) throw e
                Yt.forget(song.id) // link lama ditolak, ambil yang baru
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun fetchOnce(ctx: Context, song: Song, out: File, onProgress: (Float) -> Unit) {
        val url = Uri.parse(Yt.streamUrl(song.id, audioQuality(ctx)))
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
            .createDataSource()
        val spec = ytPrepareSpec(DataSpec(Uri.parse("https://music.youtube.com/watch?v=${song.id}")), url)
        try {
            val total = http.open(spec)
            val buf = ByteArray(32 * 1024)
            var done = 0L
            out.outputStream().buffered().use { os ->
                while (true) {
                    val n = http.read(buf, 0, buf.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    os.write(buf, 0, n)
                    done += n
                    onProgress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f)
                    if (!jobs.containsKey(song.id)) throw kotlinx.coroutines.CancellationException("dibatalkan")
                }
            }
            if (done == 0L) throw IOException("File kosong")
        } finally {
            runCatching { http.close() }
        }
    }
}

/** Tombol unduh: ikon unduh -> lingkaran progres (ketuk buat batal) -> centang hijau kalau sudah diunduh */
@Composable
fun DownloadButton(song: Song, store: Store, ctx: Context, size: Dp = 28.dp, idleTint: Color = Color.White) {
    val progress = store.dlProgress[song.id]
    val done = store.isDownloaded(song.id)
    Box(
        Modifier.size(size).pressable(0.8f) {
            when {
                done -> Toast.makeText(ctx, tx("Sudah diunduh. Hapus lewat Koleksi › Diunduh."), Toast.LENGTH_SHORT).show()
                progress != null -> { Downloads.cancel(store, song.id); Toast.makeText(ctx, tx("Unduhan dibatalkan"), Toast.LENGTH_SHORT).show() }
                song.id.isEmpty() -> Unit
                else -> Downloads.start(ctx, store, song)
            }
        },
        contentAlignment = Alignment.Center
    ) {
        when {
            done -> Icon(Icons.Rounded.DownloadDone, null, tint = Color(0xFF3DD68C), modifier = Modifier.size(size))
            progress != null -> {
                if (progress < 0f) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(size * 0.75f))
                else CircularProgressIndicator(
                    progress = { progress }, color = Color.White, trackColor = Color(0x33FFFFFF),
                    strokeWidth = 2.dp, modifier = Modifier.size(size * 0.75f)
                )
            }
            else -> Icon(Icons.Rounded.Download, null, tint = idleTint, modifier = Modifier.size(size))
        }
    }
}
