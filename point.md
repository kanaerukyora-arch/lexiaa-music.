# point.md — Handoff LEXIAA MUSIC (lanjut di akun/AI lain)

> Salin file ini + zip project ke chat baru, lalu bilang: "lanjutkan dari point.md, kerjakan Tahap X".
> Pemakaian PRIBADI saja. Sumber musik = YouTube Music lewat NewPipe Extractor (melanggar ToS YouTube, bukan untuk Play Store/disebar).

## 1. Status sekarang (v0.2)
Sudah ditulis (BELUM PERNAH DIBUILD/DIUJI, kode ditulis tanpa compiler):
- Cari lagu (YouTube Music, filter Songs) -> hasil dengan cover, judul, artis, durasi.
- Tap lagu -> diputar; sisa hasil pencarian jadi antrean.
- Player penuh: seek bar, play/pause, next, previous, shuffle, repeat (off/all/one).
- Mini-player di bawah, Beranda dengan Mood chip (memicu pencarian).
- Background playback: Media3 ExoPlayer + MediaSessionService (notifikasi media + lock screen otomatis).
- URL stream diminta ulang tiap lagu dimuat (ResolvingDataSource), cache 20 menit.

Belum ada: Favorite, Playlist, Riwayat, database, rekomendasi Balanced, Smart Queue, sleep timer, lirik, genre.

## 2. Peta file (app/src/main/java/com/lexiaa/music/)
- `MusicRepository.kt` — satu-satunya yang bicara ke YouTube (search + streamUrl). Calon "Provider Adapter".
- `NewPipeDownloader.kt` — HTTP OkHttp untuk NewPipe Extractor.
- `PlaybackService.kt` — ExoPlayer + MediaSession; URI palsu `lexiaa://play/<videoId>` di-resolve ke URL asli.
- `MainViewModel.kt` — koneksi MediaController, state UI, aksi play/next/seek/dll.
- `MainActivity.kt` — semua layar Compose (Beranda, Cari, MiniPlayer, PlayerScreen).
- `LexiaaApp.kt` — init NewPipe.

## 3. LANGKAH PERTAMA (wajib): bikin build hijau
1. Upload isi zip ke root repo (hapus isi repo lama), push ke `main`.
2. Buka GitHub -> Actions -> lihat build. Kalau merah, copy 30-50 baris log error terakhir ke AI, minta perbaiki.
3. Tebakan error yang paling mungkin:
   - `Could not find com.github.TeamNewPipe:NewPipeExtractor:v0.24.8` -> versi/tag salah. Cek tag terbaru di github.com/TeamNewPipe/NewPipeExtractor/releases, ganti di `app/build.gradle.kts`.
   - Error nama method NewPipe (`thumbnails`, `audioStreams`, `content`, `getSearchExtractor`) -> API berubah antar versi; samakan dengan versi yang dipakai.
   - Error duplikat file META-INF -> tambah di `packaging.resources.excludes`.
   - Error Media3/Compose versi -> naikkan versi bersamaan.
4. Install `app-debug.apk` dari Artifacts, tes: cari lagu -> putar -> kunci layar -> cek notifikasi.

## 4. Masalah yang kemungkinan muncul saat tes
- Lagu 403 / tidak mau putar: URL googlevideo butuh header/klien tertentu. Coba naikkan versi NewPipe; kalau tetap, pertimbangkan pakai data source dari NewPipe (chunked range) atau stream m4a bukan opus.
- Lagu putus-putus/lambat: YouTube men-throttle. Solusi umum: request per-potongan (`&range=`) atau pilih stream lain.
- Tiba-tiba semua rusak setelah lama: YouTube ubah sistem -> update versi NewPipe Extractor (ini normal, pasti terjadi berkala).
- Notifikasi tidak muncul di Android 13+: izin POST_NOTIFICATIONS ditolak.
- Hasil pencarian bukan "lagu" murni: filter MUSIC_SONGS kadang kosong; fallback ke pencarian biasa.

## 5. Roadmap (urut kerja, sesuai txt konsep)
**Tahap 1 — sisa:**
- [ ] Verifikasi semua kontrol berfungsi nyata (play, pause, next, prev, seek, shuffle, repeat).
- [ ] Layar Antrean (Queue): lihat, hapus, geser urutan.
- [ ] Tangani error jaringan/stream rapi (retry, skip otomatis sudah ada dasarnya).
- [ ] Pencarian: toleran typo (YouTube sudah cukup), simpan riwayat pencarian.

**Tahap 2 — Koleksi (pakai Room):**
- [ ] Tabel: songs, favorites, playlists, playlist_songs(position), history, search_history.
- [ ] Favorite (tombol hati di player, mini-player, daftar).
- [ ] Playlist: buat, rename, tambah/hapus lagu, atur urutan, putar semua.
- [ ] Riwayat pemutaran (catat saat lagu >30 detik diputar).
- [ ] Layar Koleksi (tab ketiga di nav bawah).

**Tahap 3 — Sistem cerdas:**
- [ ] Genre: ambil dari metadata YouTube Music/tag; fallback = mood dari kata kunci.
- [ ] Balanced Recommendation: skor = genre cocok (bobot terbesar) + artis beda/sama (batasi) + favorit (+) + sering di-skip (-) + baru diputar (dibuang).
- [ ] Smart Queue: isi antrean otomatis saat sisa < 3 lagu (pakai "related/radio" dari NewPipe sebagai kandidat, lalu skor sendiri).
- [ ] Similar Songs, Discover, Mood Selector yang lebih pintar.

**Tahap 4 — Android:**
- [ ] Sleep Timer.
- [ ] Audio focus & headset button (sebagian sudah dari Media3), uji lock screen.
- [ ] Pilihan kualitas audio (pilih AudioStream by bitrate; tampilkan "Opus · 125 kbps").
- [ ] Lirik (cari provider yang boleh dipakai; opsional).

**Tahap 5 — Optimasi:**
- [ ] Multi-source: buat interface `MusicProvider` (search, streamUrl, metadata) -> pindahkan kode YouTube ke `YouTubeProvider`; `SearchAggregator` gabung & hilangkan duplikat.
- [ ] Release build bertanda tangan (signing) untuk pemakaian pribadi.
- [ ] Tes di beberapa HP.

## 6. Catatan desain (dari txt konsep)
- UI: clean, minimalis, glassmorphism halus, cover & info lagu diprioritaskan. Warna aksen emas/olive: bg `#0A0B0E`, panel `#18191F`, gold `#CDBE91`.
- Jangan simpan URL stream sebagai permanen; simpan `videoId` saja.
- Data lokal dulu (Room); akun/cloud nanti kalau perlu.

## 7. Prompt siap pakai untuk AI berikutnya
"Ini project Android Kotlin Compose bernama Lexiaa Music (zip terlampir + point.md). Ini app pribadi pakai NewPipe Extractor + Media3. Mulai dari bagian 3 di point.md: bantu perbaiki error build dari log ini: [paste log]. Setelah hijau, lanjut Tahap 2 (Room: favorite, playlist, riwayat)."
