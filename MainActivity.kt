package com.lexiaa.music

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home as HomeLine
import androidx.compose.material.icons.outlined.Search as SearchLine
import androidx.compose.material.icons.outlined.LibraryMusic as LibraryMusicLine
import androidx.compose.material.icons.outlined.SmartDisplay as SmartDisplayLine
import androidx.compose.material.icons.outlined.MenuBook as MenuBookLine
import androidx.compose.material.icons.outlined.LocalFireDepartment as LocalFireDepartmentLine
import androidx.compose.material.icons.outlined.AutoStories as AutoStoriesLine
import androidx.compose.material.icons.outlined.Settings as SettingsLine
import androidx.compose.material.icons.outlined.Info as InfoLine
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private lateinit var ctrl: PlayerController
    private lateinit var store: Store
    private var voiceText by mutableStateOf<String?>(null)

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == RESULT_OK && !text.isNullOrBlank()) voiceText = text
    }

    private fun startVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bilang judul, artis, atau potongan lirik")
        }
        try { voice.launch(i) } catch (e: Exception) {
            Toast.makeText(this, "HP lu nggak support pengenal suara", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        store = Store.get(applicationContext)
        Account.init(applicationContext) // login Google + sinkron data (kalau sudah masuk)
        GameMode.sync(applicationContext)
        ctrl = PlayerController(applicationContext, store)
        ctrl.connect()
        MangaUpdateWorker.schedule(applicationContext)
        if (intent?.getBooleanExtra("openManga", false) == true) openMangaRequest.value = true
        handleDetectIntent(intent)
        DetectBg.resume(applicationContext) // tombol melayang deteksi lagu: muncul lagi kalau saklarnya menyala
        Room.attach(applicationContext, ctrl) // dengarkan bersama
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                App(ctrl, store, onMic = { startVoice() }, voiceText = voiceText, onVoiceConsumed = { voiceText = null })
            }
        }
    }

    override fun onResume() { super.onResume(); Account.onForeground() }
    override fun onStop() { super.onStop(); Account.onBackground() }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("openManga", false)) openMangaRequest.value = true
        handleDetectIntent(intent)
    }

    /** Ketukan notifikasi hasil deteksi lagu */
    private fun handleDetectIntent(i: Intent?) {
        if (i == null) return
        if (i.getBooleanExtra("detectPlay", false)) detectPlayRequest.value = true
        if (i.getBooleanExtra("detectSearch", false)) detectSearchRequest.value = true
        if (i.getBooleanExtra("detectMic", false)) detectMicRequest.value = true
    }

    override fun onDestroy() {
        FloatingTube.hide() // jendela video melayang butuh pemutar; tutup dulu sebelum pemutar dilepas
        ctrl.release() // service tetap jalan; musik lanjut di latar belakang
        KuramanimeRepository.release() // hancurkan WebView tersembunyi Kuramanime
        super.onDestroy()
    }
}

@Composable
fun App(ctrl: PlayerController, store: Store, onMic: () -> Unit, voiceText: String?, onVoiceConsumed: () -> Unit) {
    val home = remember { HomeData(store) }
    LaunchedEffect(Unit) { home.load() }
    var pendingQuery by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) } // 0 Beranda, 1 Cari, 2 Koleksi, 3 Profil, 4 Tentang
    val libNav = remember { LibNav() }
    val profNav = remember { ProfNav() }
    val yt = remember { YtNav() } // menu YouTube (dibuka dari sidebar)
    var showPlayer by remember { mutableStateOf(false) }
    var showDetect by remember { mutableStateOf(false) } // pop-up deteksi lagu
    var searchActive by remember { mutableStateOf(false) } // kolom cari lagi dipakai: back nutup itu dulu
    var showManga by rememberSaveable { mutableStateOf(false) } // pembaca manga (menutupi seluruh layar)
    LaunchedEffect(openMangaRequest.value) { if (openMangaRequest.value) { showManga = true; openMangaRequest.value = false } }
    var novelLocked by rememberSaveable { mutableStateOf(false) }
    var novelCountry by rememberSaveable { mutableStateOf<String?>(null) }
    var novelGenre by rememberSaveable { mutableStateOf<String?>(null) }
    var komikLocked by rememberSaveable { mutableStateOf(false) } // dibuka dari sidebar: satu jenis/sumber aja
    var showAnime by rememberSaveable { mutableStateOf(false) } // nonton anime (menutupi seluruh layar)
    var showDracin by rememberSaveable { mutableStateOf(false) } // nonton dracin (menutupi seluruh layar)
    var showTerabox by rememberSaveable { mutableStateOf(false) } // terabox (menutupi seluruh layar)
    var showTxtImg by rememberSaveable { mutableStateOf(false) } // Teks ke Gambar (menutupi seluruh layar)
    var showMediaDl by rememberSaveable { mutableStateOf(false) } // unduh media TikTok/IG/YT/FB/Pinterest/Spotify (menutupi seluruh layar)
    var aiAnimeQ by remember { mutableStateOf<String?>(null) } // judul dari tombol Lexiaa AI
    var aiMangaQ by remember { mutableStateOf<String?>(null) }
    var showAi by rememberSaveable { mutableStateOf(false) } // Lexiaa AI (menutupi seluruh layar)
    var showHd by rememberSaveable { mutableStateOf(false) } // HD-in foto & video (menutupi seluruh layar)
    var showBeautyPlus by rememberSaveable { mutableStateOf(false) } // BeautyPlus AI HD (menutupi seluruh layar)
    var showVirtualNumber by rememberSaveable { mutableStateOf(false) }
    var showTools by rememberSaveable { mutableStateOf(false) } // Shortlink + WhatsApp Channel Reaction
    var showRoom by rememberSaveable { mutableStateOf(false) } // dengarkan bersama (menutupi seluruh layar; musik tetap jalan kalau ditutup)
    var showStickerSearch by rememberSaveable { mutableStateOf(false) } // pencarian sticker pack Sticker.ly
    var showNovel by rememberSaveable { mutableStateOf(false) } // Lexiaa Novel (menutupi seluruh layar)
    var splash by rememberSaveable { mutableStateOf(!Perf.low) } // animasi buka aplikasi, sekali per buka
    val appCtx = LocalContext.current
    // kalau saklar "Beri tahu saat ada pembaruan" nyala: cek rilis baru sekali pas aplikasi dibuka
    LaunchedEffect(Unit) { delay(4000); runCatching { UpdateCheck.notifyIfNewer(appCtx) } }

    // update posisi lagu tiap 0,5 dtk
    LaunchedEffect(ctrl.player) { while (true) { ctrl.tick(); delay(if (Perf.low) 1000L else if (Perf.high) 250L else 500L) } }

    // tumpukan layar detail (artis / album) di atas tab
    val stack = remember { mutableStateListOf<Dest>() }
    val nav = remember { NavActions(artist = { stack.add(Dest.ArtistD(it)) }, album = { stack.add(Dest.AlbumD(it)) }) }
    fun go(i: Int) {
        stack.clear()
        if (i == tab) libNav.reset() // ketuk tab Koleksi lagi = balik ke halaman utamanya
        profNav.reset()              // Profil selalu mulai dari halaman awal (bukan nyangkut di Pengaturan/Riwayat)
        tab = i
    }

    // tombol "Buka ..." dari Lexiaa AI: tutup chat AI, lalu buka menu yang diminta
    SideEffect {
        AiNav.handler = { key, arg ->
            showAi = false
            when (key) {
                "home" -> go(0)
                "search" -> go(1)
                "library" -> go(2)
                "profile" -> go(3)
                "about" -> go(4)
                "manga" -> { aiMangaQ = null; showManga = true }
                "cari_manga" -> { aiMangaQ = arg; showManga = true }
                "novel" -> showNovel = true
                "anime" -> { aiAnimeQ = null; showAnime = true }
                "cari_anime" -> { aiAnimeQ = arg; showAnime = true }
                "dracin" -> showDracin = true
                "unduh" -> showMediaDl = true
                "beautyplus" -> showBeautyPlus = true
                "tools" -> showTools = true
                "room" -> showRoom = true
                "youtube" -> yt.open = true
                "detect" -> showDetect = true
                "spotify" -> { go(3); profNav.pendingImport = true }
                "history", "game", "record", "settings", "theme" -> { go(3); profNav.openPage(key) }
                else -> {}
            }
        }
    }
    DisposableEffect(Unit) { onDispose { AiNav.handler = null } }

    // ketukan notifikasi hasil deteksi lagu (latar belakang)
    LaunchedEffect(detectPlayRequest.value) {
        if (detectPlayRequest.value) {
            detectPlayRequest.value = false
            val s = detectPending
            detectPending = null
            if (s != null) {
                var t = 0
                while (ctrl.player == null && t < 20) { delay(250); t++ } // tunggu pemutar siap kalau app baru dibuka
                if (s.video) { ctrl.playVideo(s); yt.open = true; yt.watching = true } else ctrl.play(s)
            }
        }
    }
    LaunchedEffect(detectSearchRequest.value) {
        if (detectSearchRequest.value) {
            detectSearchRequest.value = false
            detectPendingQuery?.let { q -> detectPendingQuery = null; pendingQuery = q; go(1) }
        }
    }
    LaunchedEffect(detectMicRequest.value) {
        if (detectMicRequest.value) { detectMicRequest.value = false; showDetect = true }
    }

    // hasil suara -> buka Cari dengan kata itu
    LaunchedEffect(voiceText) {
        voiceText?.let { pendingQuery = it; go(1); onVoiceConsumed() }
    }

    val backdrop = rememberBackdrop()
    CompositionLocalProvider(LocalNav provides nav, LocalBackdrop provides backdrop,
        androidx.compose.foundation.LocalIndication provides StudioIndication) {
    Box(Modifier.fillMaxSize().background(Bg)) {
      // isi layar = sumber blur buat kaca bar bawah & mini player
      Box(Modifier.fillMaxSize().backdropSource(backdrop).background(Bg)) {
        Crossfade(tab, animationSpec = tween(if (Perf.low) 80 else if (Perf.high) 320 else 220), label = "tab") { t ->
            when (t) {
                0 -> HomeScreen(!home.loaded, home, store, onMood = { pendingQuery = it; go(1) }, onPlay = { list, i -> ctrl.play(list[i]) })
                1 -> SearchScreen(ctrl, store, pendingQuery, onMic = onMic, onActive = { searchActive = it }) { pendingQuery = null }
                2 -> LibraryScreen(ctrl, store, libNav)
                3 -> ProfileScreen(store, ctrl, profNav, onMic = onMic, onAbout = { go(4) }, onManga = { MangaStore.get(appCtx).chooseKind(0); showManga = true }, onAnime = { showAnime = true }, onHd = { showHd = true }, onDracin = { showDracin = true }, onTerabox = { showTerabox = true }, onMediaDl = { showMediaDl = true }, onTxtImg = { showTxtImg = true }, onNovel = { showNovel = true }, onRoom = { showRoom = true }, onAi = { showAi = true }, onBeautyPlus = { showBeautyPlus = true }, onVirtualNumber = { showVirtualNumber = true }, onTools = { showTools = true }, onStickers = { showStickerSearch = true })
                else -> AboutScreen(onBack = { go(0) })
            }
        }

        // layar detail: halaman artis / album, geser masuk dari kanan
        AnimatedContent(
            targetState = stack.lastOrNull(),
            transitionSpec = { (slideInHorizontally(tween(280)) { it / 4 } + fadeIn(tween(280))) togetherWith fadeOut(tween(180)) },
            modifier = Modifier.fillMaxSize(),
            label = "dest"
        ) { d ->
            when (d) {
                is Dest.ArtistD -> ArtistScreen(d.name, ctrl, store) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                is Dest.AlbumD -> AlbumScreen(d.album, ctrl, store) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                null -> Box(Modifier.size(0.dp))
            }
        }
      }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlayCircle(48.dp, CircleBtn, Color.White, Icons.Rounded.Search) { go(1) }
                PlayCircle(48.dp, CircleBtn, Color.White, Icons.Rounded.GraphicEq) { showDetect = true }
                PlayCircle(48.dp, CircleBtn, Color.White, Icons.Rounded.Mic) { onMic() }
            }
            MiniPlayer(ctrl, store, onOpen = { showPlayer = true })
            BottomBar(tab) { go(it) }
        }

        val mg = remember { MangaStore.get(appCtx) }
        fun komik(label: String, source: String = "") {
            Doujin.only = source; Doujin.lockType = ""; Doujin.lockGenre = ""; komikLocked = true
            mg.chooseKind(MKinds.indexOfFirst { it.label == label }); showManga = true
        }
        fun novel(country: String?, genre: String?) {
            novelCountry = country; novelGenre = genre; novelLocked = country != null || genre != null; showNovel = true
        }
        if (stack.isEmpty()) SideMenu(listOf(
            SideItem(tx("Beranda"), Icons.Outlined.HomeLine, active = tab == 0) { go(0) },
            SideItem(tx("Cari"), Icons.Outlined.SearchLine, active = tab == 1) { go(1) },
            SideItem(tx("Koleksi"), Icons.Outlined.LibraryMusicLine, active = tab == 2) { go(2) },
            SideItem("YouTube", Icons.Outlined.SmartDisplayLine) { yt.open = true },
            SideItem("Komik", Icons.Outlined.MenuBookLine, listOf("Manhwa", "Manga", "Manhua", "Webtoon").map { k -> k to { komik(k) } }, group = "BACAAN"),
            SideItem("Doujin 18+", Icons.Outlined.LocalFireDepartmentLine,
                if (mg.adultOk) listOf("Doujindesu" to "desu", "Dojing" to "dojing", "Komiktap" to "komiktap", "KomikDewasa" to "komdew", "AreaKomik" to "area")
                    .map { (name, id) -> name to { komik("Doujin", id) } }
                else listOf(tx("Umur gue 18+") to { mg.confirmAdult() }), group = "BACAAN"),
            SideItem("Lexiaa Novel", Icons.Outlined.AutoStoriesLine,
                ARCH_COUNTRIES.map { (code, name) -> name to { novel(code, null) } }, group = "BACAAN"),
            SideItem(tx("Pengaturan"), Icons.Outlined.SettingsLine, group = "LAINNYA") { go(3); profNav.openPage("settings") },
            SideItem(tx("Tentang"), Icons.Outlined.InfoLine, group = "LAINNYA", active = tab == 4) { go(4) }
        ), showButton = !(tab == 2 && libNav.canBack) && !(tab == 3 && profNav.canBack) && tab != 4) { go(3) }

        AnimatedVisibility(showPlayer, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            NowPlaying(ctrl, store, onArtist = { showPlayer = false; nav.artist(it) }, onClose = { showPlayer = false })
        }

        // Pencarian sticker pack Sticker.ly
        AnimatedVisibility(showStickerSearch, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            StickerSearchApp(onClose = { showStickerSearch = false })
        }

        // Menu YouTube: layar penuh di atas aplikasi. Video diputar lewat service pemutar, jadi suara tetap jalan di latar / layar mati.
        AnimatedVisibility(yt.open, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            YtApp(ctrl, yt)
        }

        // Baca Manga: layar penuh di atas semuanya (musik tetap jalan di latar)
        AnimatedVisibility(showManga, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            MangaApp(initialSearch = aiMangaQ, locked = komikLocked, onClose = { showManga = false; aiMangaQ = null; komikLocked = false; Doujin.only = ""; Doujin.lockType = ""; Doujin.lockGenre = "" })
        }

        // Nonton Anime: layar penuh di atas semuanya (musik dijeda saat video diputar)
        AnimatedVisibility(showAnime, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            AnimeApp(ctrl, initialSearch = aiAnimeQ, onClose = { showAnime = false; aiAnimeQ = null })
        }

        // Nonton Dracin: layar penuh di atas semuanya (musik dijeda saat video diputar)
        AnimatedVisibility(showDracin, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            DracinApp(ctrl, onClose = { showDracin = false })
        }

        // Terabox: layar penuh di atas semuanya (musik dijeda saat video diputar)
        AnimatedVisibility(showTerabox, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            TeraboxApp(ctrl, onClose = { showTerabox = false })
        }

        // Unduh Media: layar penuh di atas semuanya
        AnimatedVisibility(showMediaDl, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            MediaDlApp(onClose = { showMediaDl = false })
        }

        // Teks ke Gambar: layar penuh di atas semuanya
        AnimatedVisibility(showTxtImg, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            TextToImageApp(onClose = { showTxtImg = false })
        }

        // HD-in Foto & Video: layar penuh di atas semuanya
        AnimatedVisibility(showHd, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            HdApp(onClose = { showHd = false })
        }

        // HD BeautyPlus: foto diproses lewat BeautyPlus atau Remini Dinonic.
        AnimatedVisibility(showBeautyPlus, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            BeautyPlusApp(onClose = { showBeautyPlus = false })
        }

        // Nomor Virtual: pilih nomor lalu cek OTP lewat API Dinonic.
        AnimatedVisibility(showVirtualNumber, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            VirtualNumberApp(onClose = { showVirtualNumber = false })
        }

        // Lexiaa Tools: shortlink providers + Keyyss WhatsApp Channel Reaction.
        AnimatedVisibility(showTools, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            LexiaaToolsApp(onClose = { showTools = false })
        }

        // Lexiaa AI: chat GPT-4o (Overchat), lagu yang disarankan bisa langsung diputar (musik tetap jalan)
        AnimatedVisibility(showAi, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            AiApp(ctrl, onClose = { showAi = false })
        }

        // Dengarkan Bersama: layar penuh. Menutup halaman TIDAK keluar dari room (musik tetap nyala); keluar lewat tombol "Keluar room".
        AnimatedVisibility(showRoom, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            RoomApp(ctrl, store, onClose = { showRoom = false })
        }

        // Light Novel: reader teks internal; musik tetap berjalan di latar.
        AnimatedVisibility(showNovel, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 }, exit = fadeOut(tween(160))) {
            NovelApp(locked = novelLocked, startCountry = novelCountry, startGenre = novelGenre, onClose = { showNovel = false; novelLocked = false })
        }

        if (splash) SplashOverlay { splash = false }
    }
    }

    AddToPlaylistDialog(store, ctrl)
    if (showDetect) DetectSongDialog(ctrl, yt, onSearch = { pendingQuery = it; go(1) }, onDismiss = { showDetect = false })

    // Tombol back HP: tutup pemutar dulu; kalau tidak di Beranda, balik ke Beranda (dari playlist, profil, cari)
    BackHandler(tab != 0 && !(tab == 1 && searchActive) && !showManga && !showAnime && !showDracin && !showTerabox && !showMediaDl && !showTxtImg && !showHd && !showBeautyPlus && !showVirtualNumber && !showTools && !showAi && !showNovel && !showRoom && !showStickerSearch) { tab = 0 }
    BackHandler(tab == 2 && libNav.canBack) { libNav.back() }   // Koleksi: mundur satu halaman dulu
    BackHandler(tab == 3 && profNav.canBack) { profNav.back() } // Profil: mundur dari Riwayat/Mode Game/Pengaturan
    BackHandler(stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) } // tutup halaman artis/album dulu
    BackHandler(showPlayer) { showPlayer = false }
    BackHandler(showRoom) { showRoom = false }
    BackHandler(showStickerSearch) { showStickerSearch = false }
    BackHandler(yt.open) { yt.back() } // YouTube: layar penuh -> nonton -> cari -> tutup menu
}
