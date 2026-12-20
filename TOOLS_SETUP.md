# Lexiaa Tools setup

Tambahkan GitHub Actions repository secrets berikut sebelum menjalankan workflow Build APK:

- `FAZZCODE_API_KEY` — Bearer key Fazzcode yang masih aktif. Karena token yang pernah ditempel di chat sudah terekspos, revoke/rotate token lama dan gunakan token baru.
- `SYLVATICA_API_KEY` — API key Sylvatica.
- `VEXO_API_KEY` — key API Vexo (vexoapi.site) untuk menu Anime: Animekompi, Anime-Indo, dan stream NekoPoi. Kosong = sumber-sumber itu dilewati dan aplikasi memakai scraping lama. API ini punya batas request (`x-ratelimit-limit: 100`), jadi sumbernya dipakai hemat (cadangan stream, cache lama).
- `YANZ_API_KEY` — key YanzAPI (yanzapi.my.id), sumber API khusus stream anime (nggak muncul di daftar). Kosong = dilewati.

Key tersebut dibaca saat build melalui `BuildConfig`. Catatan: nilai `BuildConfig` di aplikasi Android tetap dapat diekstrak dari APK; GitHub Secrets melindungi source/workflow, bukan menyembunyikan key dari pemilik APK. Untuk key bernilai tinggi, gunakan backend/proxy milik sendiri.

## Batas dokumentasi provider

- Fazzcode `GET /api/bypass`: contoh yang diberikan tidak menyertakan skema request. Implementasi mengirim URL sebagai query `url`.
- Fazzcode `POST /api/rip-bypass`: contoh hanya menunjukkan body `{ "param": "nilai" }`. Implementasi mengirim URL sebagai `param`.
- Konfirmasi kedua nama parameter tersebut dengan penyedia API sebelum menganggap kedua endpoint teruji.
- Sylvatica Linkvertise mengikuti parameter `url` dan `apikey` yang ditunjukkan pada endpoint.
- Keyyss mengikuti endpoint `POST /api/react`, header `Content-Type` dan `X-Device-Fingerprint`, serta body `url`, `deviceFingerprint`, `emojis`, `turnstileToken`. Token Turnstile wajib token valid dari alur verifikasi resmi. Aplikasi tidak membuat token dummy, tidak memalsukan fingerprint, dan tidak menghindari cooldown.

## Build

Jalankan workflow **Build APK** setelah kedua GitHub Secrets disetel. Build lokal tidak dijalankan di lingkungan penyuntingan ini karena Gradle dan Android SDK tidak tersedia.
