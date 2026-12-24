plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("com.google.gms.google-services") version "4.4.2" // baca google-services.json (Firebase)
}

// build output di luar folder repo, biar source "." gak ikut nyedot file hasil build
layout.buildDirectory.set(file("../musikku-build"))

// Ikon ditaruh flat di root repo (biar gampang upload dari HP). Task ini yang nyusun jadi folder res saat build.
val iconRes: File = layout.buildDirectory.get().asFile.resolve("generated-res")
val prepareIconRes = tasks.register("prepareIconRes") {
    val root = projectDir
    val out = iconRes
    doLast {
        fun put(from: String, dir: String, name: String) {
            val d = File(out, dir); d.mkdirs()
            File(root, from).copyTo(File(d, name), overwrite = true)
        }
        out.deleteRecursively()
        put("ic_launcher_fg.png", "drawable-nodpi", "ic_launcher_fg.png")
        put("ic_launcher_bg.png", "drawable-nodpi", "ic_launcher_bg.png")
        put("ic_launcher_legacy.png", "mipmap-nodpi", "ic_launcher.png") // Android 7.x
        // aset Splash + About Lexiaa (flat di root repo, disusun jadi res saat build)
        put("lexiaa_symbol.png", "drawable-nodpi", "lexiaa_symbol.png")
        put("lexiaa_wordmark.png", "drawable-nodpi", "lexiaa_wordmark.png")
        put("lexiaa_tube.png", "drawable-nodpi", "lexiaa_tube.png") // logo menu Lexiaa Tube
        put("waifu_diem.png", "drawable-nodpi", "waifu_diem.png")
        put("waifu_ngomong.png", "drawable-nodpi", "waifu_ngomong.png")
        put("waifu_kedip.png", "drawable-nodpi", "waifu_kedip.png")
        put("waifu_mikir.png", "drawable-nodpi", "waifu_mikir.png")
        put("waifu_seneng.png", "drawable-nodpi", "waifu_seneng.png")
        put("waifu_kaget.png", "drawable-nodpi", "waifu_kaget.png")
        put("waifu_malu.png", "drawable-nodpi", "waifu_malu.png")
        put("ic_stat_lexiaa.png", "drawable-nodpi", "ic_stat_lexiaa.png") // ikon kecil notifikasi pemutar
        // ikon love di notifikasi pemutar (putih; warna diatur sistem)
        val dr = File(out, "drawable"); dr.mkdirs()
        File(dr, "ic_like.xml").writeText(
            """<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFF" android:pathData="M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z" />
</vector>
"""
        )
        File(dr, "ic_like_off.xml").writeText(
            """<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFF" android:pathData="M16.5,3c-1.74,0 -3.41,0.81 -4.5,2.09C10.91,3.81 9.24,3 7.5,3 4.42,3 2,5.42 2,8.5c0,3.78 3.4,6.86 8.55,11.54L12,21.35l1.45,-1.32C18.6,15.36 22,12.28 22,8.5 22,5.42 19.58,3 16.5,3zM12.1,18.55l-0.1,0.1 -0.1,-0.1C7.14,14.24 4,11.39 4,8.5 4,6.5 5.5,5 7.5,5c1.54,0 3.04,0.99 3.57,2.36h1.87C13.46,5.99 14.96,5 16.5,5c2,0 3.5,1.5 3.5,3.5 0,2.89 -3.14,5.74 -7.9,10.05z" />
</vector>
"""
        )
        // font halaman Cari Stiker & Unduh Media
        for (w in listOf("regular", "medium", "bold")) put("poppins_$w.ttf", "font", "poppins_$w.ttf")
        put("dev_photo.jpg", "drawable-nodpi", "dev_photo.jpg")
        put("about_poster.jpg", "drawable-nodpi", "about_poster.jpg")
        put("about_header.mp4", "raw", "about_header.mp4")
        val v26 = File(out, "mipmap-anydpi-v26"); v26.mkdirs()
        File(v26, "ic_launcher.xml").writeText(
            """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_bg" />
    <foreground android:drawable="@drawable/ic_launcher_fg" />
</adaptive-icon>
"""
        )
    }
}
tasks.configureEach {
    if (name == "preBuild" || (name.endsWith("Resources") && (name.startsWith("merge") || name.startsWith("generate") || name.startsWith("package")))) {
        dependsOn(prepareIconRes)
    }
}

android {
    namespace = "com.lexiaa.music"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lexiaa.music"
        minSdk = 24
        targetSdk = 35
        // versionCode otomatis naik tiap build di GitHub Actions, jadi APK baru selalu bisa menimpa yang lama
        versionCode = 100 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
        versionName = "1.8"
        // token AudD (deteksi lagu) diisi dari GitHub Secret AUDD_TOKEN saat build; kosong = fitur tampil pesan "token belum dipasang"
        buildConfigField("String", "AUDD_TOKEN", "\"${System.getenv("AUDD_TOKEN") ?: ""}\"")
        // Token API pencarian Sticker.ly (GitHub Secret STICKERLY_TOKEN)
        buildConfigField("String", "STICKERLY_TOKEN", "\"${System.getenv("STICKERLY_TOKEN") ?: ""}\"")
        buildConfigField("String", "KYZZ_API_KEY", "\"${System.getenv("KYZZ_API_KEY") ?: ""}\"")
        // API tools: kunci disediakan lewat GitHub Actions Secrets, bukan ditulis di source.
        val fazzcodeKey = (System.getenv("FAZZCODE_API_KEY") ?: "").replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "FAZZCODE_API_KEY", "\"$fazzcodeKey\"")
        val sylvaticaKey = (System.getenv("SYLVATICA_API_KEY") ?: "").replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "SYLVATICA_API_KEY", "\"$sylvaticaKey\"")
        // BeautyPlus Dinonic API key (GitHub Actions Secret DINONIC_API_KEY)
        // dibersihkan: spasi/enter yang ikut ke-paste dibuang, tanda kutip/backslash di-escape supaya build nggak pecah
        val dinonicKey = (System.getenv("DINONIC_API_KEY") ?: "").replace(Regex("\\s"), "").replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "DINONIC_API_KEY", "\"$dinonicKey\"")
        // kunci Lexiaa AI (Gemini fazzcode): GitHub Secret GEMINI_KEY; kalau kosong ikut WEBTOON_KEY (kuncinya sama-sama fazzcode)
        val geminiKey = System.getenv("GEMINI_KEY")?.takeIf { it.isNotBlank() } ?: System.getenv("WEBTOON_KEY") ?: ""
        buildConfigField("String", "GEMINI_KEY", "\"$geminiKey\"")
        // kunci API Webtoon (fazzcode) diisi dari GitHub Secret WEBTOON_KEY saat build; kosong = Webtoon tampil pesan "kunci belum dipasang"
        buildConfigField("String", "WEBTOON_KEY", "\"${System.getenv("WEBTOON_KEY") ?: ""}\"")
        // API anime Vexo (Animekompi / Anime-Indo / NekoPoi stream): GitHub Secret VEXO_API_KEY; kosong = sumber-sumber itu dilewati
        val vexoKey = (System.getenv("VEXO_API_KEY") ?: "").replace(Regex("\\s"), "").replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "VEXO_API_KEY", "\"$vexoKey\"")
        // API stream YanzAPI (yanzapi.my.id): GitHub Secret YANZ_API_KEY; kosong = sumber ini dilewati
        val yanzKey = (System.getenv("YANZ_API_KEY") ?: "").replace(Regex("\\s"), "").replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "YANZ_API_KEY", "\"$yanzKey\"")
    }

    // Kunci tanda tangan TETAP (file lexiaa.keystore di repo). Tanpa ini tiap build di GitHub
    // dapat kunci acak baru, dan HP menolak update ("aplikasi tidak terinstal / konflik").
    signingConfigs {
        create("lexiaa") {
            storeFile = file("lexiaa.keystore")
            storePassword = "lexiaa123"
            keyAlias = "lexiaa"
            keyPassword = "lexiaa123"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("lexiaa") }
        getByName("release") { signingConfig = signingConfigs.getByName("lexiaa") }
    }

    // build release jangan digagalkan lint (kita cuma butuh APK-nya)
    lint { checkReleaseBuilds = false; abortOnError = false }

    buildFeatures { compose = true; buildConfig = true }

    // video About harus tersimpan tanpa kompresi supaya bisa dibuka lewat file descriptor
    androidResources { noCompress += listOf("mp4") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true // wajib buat NewPipeExtractor
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        resources.excludes += setOf(
            "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/LICENSE*", "META-INF/NOTICE*",
            "META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/**", "META-INF/*.kotlin_module"
        )
    }

    // Struktur flat: semua .kt + AndroidManifest.xml langsung di root repo
    sourceSets.getByName("main") {
        manifest.srcFile("AndroidManifest.xml")
        java.setSrcDirs(listOf("."))
        res.setSrcDirs(listOf(iconRes))
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Pemutar + background play + notifikasi media
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("androidx.media3:media3-datasource:1.4.1")
    implementation("androidx.media3:media3-database:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1") // nonton anime: stream .m3u8
    implementation("androidx.media3:media3-ui:1.4.1")            // nonton anime: PlayerView + kontrol

    implementation("androidx.work:work-runtime-ktx:2.9.1") // cek update manga di latar

    // Cover lagu
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Ambil katalog & stream YouTube Music
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.1") // parser HTML Komiku
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5")

    // Akun: login Google (Credential Manager) + Firebase Auth + sinkron data ke Firestore
    implementation(platform("com.google.firebase:firebase-bom:33.7.0")) // cocok sama Kotlin 2.0.21
    implementation("com.google.firebase:firebase-auth")
    // Firestore diakses lewat REST (OkHttp) di Account.kt: SDK-nya bentrok sama protobuf NewPipe
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    // Dengarkan Bersama: bikin QR room (zxing core) + scan QR lewat pemindai Google (tanpa izin kamera)
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
