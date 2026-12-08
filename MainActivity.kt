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
import kotlinx.coroutines.delay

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
    val home = remember { HomeData(store) }
    LaunchedEffect(Unit) { home.load() }
    var pendingQuery by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var showPlayer by remember { mutableStateOf(false) }

    // update posisi lagu tiap 0,5 dtk
    LaunchedEffect(ctrl.player) { while (true) { ctrl.tick(); delay(500) } }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Crossfade(tab, label = "tab") { t ->
            when (t) {
                0 -> HomeScreen(!home.loaded, home, onMood = { pendingQuery = it; tab = 1 }, onPlay = { list, i -> ctrl.playList(list, i) })
                1 -> SearchScreen(ctrl, store, pendingQuery) { pendingQuery = null }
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
