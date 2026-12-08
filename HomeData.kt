package com.lexiaa.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Isi Beranda, dari lagu asli YouTube Music (lengkap dengan cover).
 * Dibentuk dari riwayat + favorit lu, dilengkapi hasil pencarian. Disimpan sebagai cache
 * biar Beranda langsung muncul pas app dibuka, lalu diperbarui di latar belakang.
 */
class HomeData(private val store: Store) {
    var quick by mutableStateOf<List<Song>>(emptyList()); private set
    var resume by mutableStateOf<List<Song>>(emptyList()); private set
    var picks by mutableStateOf<List<Song>>(emptyList()); private set
    var favs by mutableStateOf<List<Song>>(emptyList()); private set
    var loaded by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set

    companion object {
        val moods = listOf("Senang", "Bersantai", "Sedih", "Romansa", "Mengisi energi", "Fokus", "Olahraga")
        val moodQueries = listOf(
            "lagu happy ceria indonesia", "lagu santai chill indonesia", "lagu sedih galau indonesia",
            "lagu romantis indonesia", "lagu semangat energik", "musik fokus instrumental", "lagu olahraga workout"
        )
    }

    private fun safe(q: String): List<Song> = runCatching { Yt.search(q) }.getOrDefault(emptyList())

    suspend fun load() {
        val cached = listOf("home_q", "home_r", "home_p", "home_f").map { store.load(it) }
        if (cached.all { it.isNotEmpty() }) {
            quick = cached[0]; resume = cached[1]; picks = cached[2]; favs = cached[3]
            loaded = true
        }

        val hist = store.history.toList()
        val topArtist = hist.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }?.key
        val r = withContext(Dispatchers.IO) {
            coroutineScope {
                val a = async { safe("lagu indonesia populer") }
                val b = async { safe("lagu galau indonesia") }
                val p = async { safe(if (topArtist != null) "$topArtist lagu terbaik" else "lagu pop indonesia hits") }
                val f = async { safe("lagu indonesia terbaik sepanjang masa") }
                listOf(a.await(), b.await(), p.await(), f.await())
            }
        }
        if (r.all { it.isEmpty() }) {
            if (!loaded) failed = true
            loaded = true
            return
        }
        failed = false
        val q = (hist + r[0]).distinctBy { it.id }.take(6)
        val used = q.map { it.id }.toSet()
        val rs = (hist.drop(6) + r[1]).distinctBy { it.id }.filter { it.id !in used }.take(3)
        val ps = r[2].filter { it.id !in used }.take(3)
        val fv = (store.favs.toList() + r[3]).distinctBy { it.id }.take(4)
        if (q.isNotEmpty()) { quick = q; store.save("home_q", q) }
        if (rs.isNotEmpty()) { resume = rs; store.save("home_r", rs) }
        if (ps.isNotEmpty()) { picks = ps; store.save("home_p", ps) }
        if (fv.isNotEmpty()) { favs = fv; store.save("home_f", fv) }
        loaded = true
    }
}
