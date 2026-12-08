package com.example.musikku

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { App() }
        }
    }
}

private val TabNames = listOf("Beranda", "Cari", "Koleksi", "Profil")

@Composable
fun App() {
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(1800); loading = false } // simulasi loading -> skeleton shimmer
    var tab by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf(Dummy.current) }
    var playing by remember { mutableStateOf(true) }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Crossfade(tab, label = "tab") { t ->
            if (t == 0) HomeScreen(loading) { current = it; playing = true }
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("${TabNames[t]} — segera hadir", color = Color.White)
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PlayCircle(48.dp, Color(0xFF262B3A), Color.White, Icons.Rounded.Mic) { }
            MiniPlayer(current, playing, { playing = !playing })
        }

        SideRail(tab) { tab = it }
    }
}
