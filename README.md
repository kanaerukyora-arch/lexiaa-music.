# Lexiaa Music — Android starter

Kerangka aplikasi Android native dengan tampilan awal terinspirasi referensi yang kamu kirim:
- Tema gelap dengan aksen olive/gold.
- Beranda, chip lagu terakhir, mood, lanjutkan, rekomendasi, dan mini-player.
- Kartu album dan mood bisa digeser horizontal (swipe kanan/kiri).
- Build APK otomatis lewat GitHub Actions setiap push ke `main` atau `master`.

## Cara pakai dari HP
1. Buat repository GitHub baru.
2. Ekstrak ZIP ini, lalu upload **isi folder** ke root repository (jangan upload folder pembungkusnya).
3. Pastikan branch utama bernama `main` (atau `master`).
4. Buka tab **Actions**. Tunggu workflow `Build Lexiaa Music APK` selesai dengan tanda centang hijau.
5. Buka run yang berhasil, scroll ke **Artifacts**, lalu unduh `Lexiaa-Music-debug-apk`.
6. Ekstrak artifact ZIP, lalu pasang `app-debug.apk` di Android.

## Catatan penting
- Ini adalah **kerangka UI awal**, belum terhubung ke katalog/API musik dan belum memutar audio sungguhan.
- Tombol play saat ini hanya mengubah ikon; menu bawah selain beranda masih placeholder.
- Swipe horizontal sudah aktif pada bagian mood, Lanjutkan, dan Andalan kamu.
- Hasil Actions adalah **debug APK** untuk pengujian. Untuk distribusi publik jangka panjang, nanti perlu konfigurasi signing release dan pengujian tambahan.
- Untuk mengubah nama aplikasi, package ID, warna, atau menghubungkan API musik, edit file di `app/src/main/java/com/lexiaa/music/MainActivity.kt`, `app/build.gradle.kts`, dan `AndroidManifest.xml`.
