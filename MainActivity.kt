package com.lexiaa.music

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var ctrl: PlayerController
    private lateinit var store: Store
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        store = Store(applicationContext)
        ctrl = PlayerController(applicationContext) { store.addHistory(it) }
        ctrl.connect()
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { App(ctrl, store) }
        }
    }

    override fun onDestroy() {
        ctrl.release() // service tetap jalan; musik lanjut di latar belakang
        super.onDestroy()
    }
}

private val TabNames = listOf("Beranda", "Cari", "Koleksi", "Profil")

@Composable
fun App(ctrl: PlayerController, store: Store) {
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(1200); loading = false }
    var tab by remember { mutableIntStateOf(0) }
    var showPlayer by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // update posisi lagu tiap 0,5 dtk
    LaunchedEffect(ctrl.player) { while (true) { ctrl.tick(); delay(500) } }

    // lagu dummy di Beranda: cari beneran di YouTube Music lalu putar
    fun playDummy(s: Song) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Yt.search("${s.title} ${s.artist}") }.getOrDefault(emptyList()) }
            if (r.isNotEmpty()) ctrl.playList(r, 0) else ctrl.showMessage("Lagu tidak ditemukan")
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Crossfade(tab, label = "tab") { t ->
            when (t) {
                0 -> HomeScreen(loading) { s -> if (s.id.isNotEmpty()) ctrl.playList(listOf(s), 0) else playDummy(s) }
                1 -> SearchScreen(ctrl, store)
                2 -> LibraryScreen(ctrl, store)
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("${TabNames[t]} — segera hadir", color = Color.White)
                }
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PlayCircle(48.dp, Color(0xFF262B3A), Color.White, Icons.Rounded.Mic) { tab = 1 }
            MiniPlayer(ctrl, store, onOpen = { showPlayer = true })
        }

        SideRail(tab) { tab = it }

        AnimatedVisibility(showPlayer, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            NowPlaying(ctrl, store) { showPlayer = false }
        }
    }
    BackHandler(showPlayer) { showPlayer = false }
}
