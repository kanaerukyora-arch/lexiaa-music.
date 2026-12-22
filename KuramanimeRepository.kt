package com.lexiaa.music

import android.content.Context
import android.util.Log
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

// =====================================================================================
//  KURAMANIME REPOSITORY - satu pintu buat UI. Daftar/detail/episode lewat KuramanimeScraper (OkHttp + Jsoup),
//  link nonton lewat KuramanimeWebView (WebView tersembunyi). Semua fungsi suspend; gagal = IOException berpesan jelas
//  (kecuali streamUrl yang sengaja return null kalau timeout / Cloudflare).
//
//  Pasang:  Application.onCreate / Activity.onCreate -> KuramanimeRepository.init(this)
//           Activity.onDestroy                       -> KuramanimeRepository.release()
//  Putar:   val u = KuramanimeRepository.streamUrl(id, slug, ep) ; ExoPlayer pakai KuramaConfig.playerHeaders
// =====================================================================================
object KuramanimeRepository {
    private const val TAG = "KuramaRepo"
    private const val STREAM_TTL = 5 * 60_000L // link m3u8 bisa bertanda tangan/kedaluwarsa: jangan disimpan lama

    private val streamCache = ConcurrentHashMap<String, Pair<Long, String>>()

    /** Siapkan scraper (cache disk) + WebView tersembunyi. Panggil di main thread. */
    fun init(ctx: Context) {
        KuramanimeScraper.init(ctx)
        KuramanimeWebView.init(ctx)
    }

    /** Hancurkan WebView & kosongkan cache link stream (panggil di onDestroy). */
    fun release() {
        KuramanimeWebView.release()
        streamCache.clear()
    }

    /** Beranda: anime sedang tayang lalu yang sudah tamat (urut update terbaru). */
    suspend fun home(): List<KuramaAnime> = KuramanimeScraper.home()

    /** Jadwal tayang per hari. Kunci urut: Senin..Minggu. */
    suspend fun schedule(): Map<String, List<KuramaAnime>> {
        val out = LinkedHashMap<String, List<KuramaAnime>>()
        for (s in KuramanimeScraper.schedule()) out[s.day] = s.animeList
        return out
    }

    /** Detail lengkap (sinopsis, genre, status, rating, jumlah episode). */
    suspend fun detail(animeId: String, slug: String): KuramaAnime = KuramanimeScraper.detail(animeId, slug)

    /** Daftar episode, urut naik. */
    suspend fun episodes(animeId: String, slug: String): List<KuramaEpisode> = KuramanimeScraper.episodes(animeId, slug)

    /** Anime sedang tayang urut update terbaru (paging). */
    suspend fun latest(page: Int = 1): List<KuramaAnime> = KuramanimeScraper.ongoing(page)

    /** Daftar per genre (slug situs, mis. "action"). */
    suspend fun genre(slug: String, page: Int = 1): List<KuramaAnime> = KuramanimeScraper.genre(slug, page)

    /** Cari anime berdasarkan judul. */
    suspend fun search(query: String, page: Int = 1): List<KuramaAnime> = KuramanimeScraper.search(query, page)

    /**
     * URL m3u8 episode lewat WebView tersembunyi (±beberapa detik; maks 15-30 detik). Null kalau timeout / diblokir.
     * Hasil di-cache 5 menit. Throw IOException cuma kalau init() belum dipanggil.
     */
    suspend fun streamUrl(animeId: String, slug: String, ep: String, server: String = KuramaConfig.DEFAULT_SERVER): String? {
        if (animeId.isBlank() || slug.isBlank() || ep.isBlank()) throw IOException("Kuramanime: animeId/slug/episode nggak boleh kosong")
        val key = "$animeId/$slug/$ep/$server"
        val now = System.currentTimeMillis()
        streamCache[key]?.let { (t, u) -> if (now - t < STREAM_TTL) { Log.d(TAG, "stream dari cache: $key"); return u } }
        val u = KuramanimeWebView.getStreamUrl(animeId, slug, ep, server)
        if (u == null) { Log.d(TAG, "stream null: $key"); return null }
        streamCache[key] = System.currentTimeMillis() to u
        return u
    }

    /** Versi praktis: langsung dari objek episode. */
    suspend fun streamUrl(ep: KuramaEpisode, server: String = KuramaConfig.DEFAULT_SERVER): String? =
        streamUrl(ep.animeId, ep.animeSlug, ep.number, server)
}
