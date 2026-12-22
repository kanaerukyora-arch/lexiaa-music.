package com.lexiaa.music

// =====================================================================================
//  KURAMANIME - model data + konfigurasi (v21.kuramanime.bet)
//  Dipakai oleh KuramanimeScraper, KuramanimeWebView, dan KuramanimeRepository.
//  Berdiri sendiri: nggak bergantung ke Anime/AEpisode di AnimeApi.kt.
// =====================================================================================

/** Konstanta situs. Kalau domain pindah lagi cukup ganti BASE di sini. */
object KuramaConfig {
    /** Selalu fetch langsung ke sini (domain lama redirect berantai: kuramanime.com -> ... -> v21). */
    const val BASE = "https://v21.kuramanime.bet"

    /** User-Agent konsisten dengan Doujin.UA, dipakai OkHttp maupun WebView. */
    const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    /** Server stream bawaan situs. Pilihan lain: "archive", "kuramadrive-v2". */
    const val DEFAULT_SERVER = "kuramadrive"
    const val SERVER_PARAM = "C2XAPerzX1BM7V9"
    val SERVERS = listOf("kuramadrive", "archive", "kuramadrive-v2")

    /** Label hari (Indonesia) -> nilai parameter ?scheduled_day= di /schedule. Urutan = urutan tampil. */
    val DAYS: List<Pair<String, String>> = listOf(
        "Senin" to "monday", "Selasa" to "tuesday", "Rabu" to "wednesday", "Kamis" to "thursday",
        "Jumat" to "friday", "Sabtu" to "saturday", "Minggu" to "sunday"
    )

    /** Header buat ExoPlayer (DefaultHttpDataSource.Factory().setDefaultRequestProperties(...)); CDN-nya biasanya cek Referer. */
    val playerHeaders: Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Referer" to "$BASE/",
        "Origin" to BASE
    )
}

/** Satu anime. Dari daftar (home/jadwal/cari) cuma sebagian field terisi; lengkapnya dari detail(). */
data class KuramaAnime(
    val id: String,                       // id numerik situs, mis. "4018"
    val slug: String,                     // mis. "one-piece"
    val title: String,
    val cover: String? = null,
    val synopsis: String = "",
    val genres: List<String> = emptyList(),
    val status: String = "",              // "Ongoing" / "Completed" / teks asli situs
    val rating: Double? = null,
    val episodes: Int = 0,                // jumlah episode (0 = belum diketahui)
    val latestEp: String = ""             // episode terbaru dari kartu daftar, mis. "12"
) {
    /** URL halaman seri di situs. */
    val url: String get() = "${KuramaConfig.BASE}/anime/$id/$slug"
}

/** Satu episode. number berupa teks karena bisa desimal ("12.5"). */
data class KuramaEpisode(
    val id: String,                       // "<animeId>:<number>"
    val number: String,
    val title: String,
    val animeId: String,
    val animeSlug: String
) {
    /** URL halaman nonton episode. */
    val url: String get() = "${KuramaConfig.BASE}/anime/$animeId/$animeSlug/episode/$number"
}

/** Jadwal tayang satu hari. */
data class KuramaSchedule(
    val day: String,                      // "Senin".."Minggu"
    val animeList: List<KuramaAnime>
)
