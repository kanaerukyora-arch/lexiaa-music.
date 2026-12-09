package com.lexiaa.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Satu rail "Mirip dengan <artis>": artis yang mirip, diambil dari radio lagu artis itu */
data class ArtistRail(val seed: String, val art: String?, val items: List<ArtistCard>)

private fun ArtistRail.toCache(): List<Song> =
    listOf(Song("seed", seed, artUrl = art)) + items.map { Song("c", it.name, artUrl = it.art) }

private fun railFromCache(l: List<Song>): ArtistRail? {
    val h = l.firstOrNull() ?: return null
    val items = l.drop(1).map { ArtistCard(it.artist, it.artUrl) }
    return if (items.isEmpty()) null else ArtistRail(h.artist, h.artUrl, items)
}

private const val MAX_RAILS = 4

/** Artis andalan: yang di-follow dulu, lalu yang paling sering diputar. Reaktif (baca state Store). */
fun topArtistCards(store: Store): List<ArtistCard> {
    val hist = store.history.toList()
    val counted = hist.filter { it.artist.isNotBlank() }.groupBy { it.artist }.entries.sortedByDescending { it.value.size }
    val arts = LinkedHashMap<String, String?>()
    store.followed.toList().forEach { n -> arts[n] = hist.firstOrNull { it.artist == n }?.artUrl }
    counted.forEach { e -> if (!arts.containsKey(e.key)) arts[e.key] = e.value.firstOrNull()?.artUrl }
    return arts.entries.take(10).map { ArtistCard(it.key, it.value) }
}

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
    var rails by mutableStateOf<List<ArtistRail>>(emptyList()); private set
    var mix by mutableStateOf<List<Song>>(emptyList()); private set
    var fresh by mutableStateOf<List<Song>>(emptyList()); private set
    var trending by mutableStateOf<List<Song>>(emptyList()); private set
    var railsLoading by mutableStateOf(true); private set
    var loaded by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set

    companion object {
        val moods = listOf("Happy", "Santai", "Galau", "Romantis", "Semangat", "Fokus", "Workout")
        val moodQueries = listOf(
            "lagu happy ceria indonesia", "lagu santai chill indonesia", "lagu sedih galau indonesia",
            "lagu romantis indonesia", "lagu semangat energik", "musik fokus instrumental", "lagu olahraga workout"
        )
    }

    private fun safe(q: String): List<Song> = runCatching { Yt.search(q) }.getOrDefault(emptyList())

    fun topArtists(): List<ArtistCard> = topArtistCards(store)

    /**
     * Rail rekomendasi. Bahan: artis yang di-follow + artis yang paling sering lu putar.
     * Buat tiap artis, ambil "radio" salah satu lagunya, lalu artis-artis yang muncul di situ = "Mirip dengan".
     */
    private suspend fun loadRails(fallback: List<Song>) {
        val hist = store.history.toList()
        val byCount = hist.map { it.artist }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        val names = ArrayList<String>()
        fun add(n: String) {
            if (n.isNotBlank() && names.size < MAX_RAILS && names.none { normArtist(it) == normArtist(n) }) names.add(n)
        }
        store.followed.toList().forEach { add(it) }
        byCount.forEach { add(it) }
        if (names.size < 3) fallback.forEach { add(it.artist) } // user baru: pakai artis dari lagu populer

        val res = withContext(Dispatchers.IO) {
            coroutineScope {
                val jobs = names.map { n ->
                    async {
                        runCatching {
                            val k = normArtist(n)
                            val seed = hist.firstOrNull { it.artist == n && it.id.isNotEmpty() }
                                ?: fallback.firstOrNull { it.artist == n && it.id.isNotEmpty() }
                                ?: safe(n).let { l -> l.firstOrNull { sameArtist(it.artist, k) } ?: l.firstOrNull() }
                            if (seed == null) null else {
                                val radio = Yt.mix(seed.id)
                                val cards = radio
                                    .filter { it.artist.isNotBlank() && !sameArtist(it.artist, k) }
                                    .distinctBy { normArtist(it.artist) }
                                    .take(10).map { ArtistCard(it.artist, it.artUrl) }
                                if (cards.isEmpty()) null else Triple(ArtistRail(n, seed.artUrl, cards), radio, seed)
                            }
                        }.getOrNull()
                    }
                }
                val f = async { safe("lagu indonesia terbaru rilis baru").take(10) }
                val t = async { safe("lagu viral trending indonesia").take(10) }
                Triple(jobs.awaitAll(), f.await(), t.await())
            }
        }

        val got = res.first.filterNotNull()
        if (got.isNotEmpty()) {
            rails = got.map { it.first }
            for (i in 0 until MAX_RAILS) store.save("home_rail_$i", got.getOrNull(i)?.first?.toCache() ?: emptyList())
            val seedId = got.first().third.id
            val m = got.first().second.filter { it.id.isNotEmpty() && it.id != seedId }.take(3)
            if (m.isNotEmpty()) { mix = m; store.save("home_mix", m) }
        }
        if (res.second.isNotEmpty()) { fresh = res.second; store.save("home_fresh", res.second) }
        if (res.third.isNotEmpty()) { trending = res.third; store.save("home_trend", res.third) }
        railsLoading = false
    }

    suspend fun load() {
        // cache rail biar langsung muncul
        val cachedRails = (0 until MAX_RAILS).mapNotNull { railFromCache(store.load("home_rail_$it")) }
        if (cachedRails.isNotEmpty()) { rails = cachedRails; railsLoading = false }
        store.load("home_mix").takeIf { it.isNotEmpty() }?.let { mix = it }
        store.load("home_fresh").takeIf { it.isNotEmpty() }?.let { fresh = it }
        store.load("home_trend").takeIf { it.isNotEmpty() }?.let { trending = it }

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
            railsLoading = false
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
        loadRails(r[0] + r[3])
    }
}
