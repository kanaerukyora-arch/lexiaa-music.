package com.lexiaa.music

import kotlin.random.Random

fun normArtist(a: String) = a.lowercase().replace(" - topic", "").replace("official", "").trim()

private fun titleKey(s: Song): String {
    val t = s.title.lowercase().replace(Regex("[(\\[].*?[)\\]]"), "").replace(Regex("[^a-z0-9]"), "")
    return t + "|" + normArtist(s.artist)
}

private class Cand(val song: Song, val score: Double, val artist: String)

/**
 * Smart Queue mode BALANCED.
 * Kandidat diambil dari "radio" YouTube Music untuk lagu yang sedang diputar (isinya lagu satu
 * genre/era/suasana), ditambah lagu lain dari artis yang sama. Lalu dinilai & disusun ulang:
 *  - genre/suasana jadi prioritas (urutan radio = skor dasar)
 *  - artis sama boleh muncul, tapi tidak berturut-turut dan dibatasi jumlahnya
 *  - lagu yang baru diputar nyaris tidak dipilih lagi
 *  - lagu/artis yang sering di-skip diturunkan, favorit dinaikkan
 */
object SmartQueue {
    private val banned = listOf("karaoke", "full album", "nonstop", "non stop", "compilation", "kompilasi", "playlist", "1 hour", "jam nonstop")
    private val lowPriority = listOf("live", "cover", "remix", "reaction", "tutorial")

    /** BLOCKING: panggil dari thread IO */
    fun build(seed: Song, store: Store, exclude: Set<String>, count: Int = 12): List<Song> {
        val seedArtist = normArtist(seed.artist)
        val mix = runCatching { Yt.mix(seed.id) }.getOrDefault(emptyList())
        val sameArtist = runCatching { Yt.search(seed.artist) }.getOrDefault(emptyList())
            .filter { normArtist(it.artist) == seedArtist }

        val base = LinkedHashMap<String, Pair<Song, Double>>()
        mix.forEachIndexed { i, s -> base.putIfAbsent(s.id, s to (1.0 - i * 0.025).coerceAtLeast(0.3)) }
        sameArtist.forEachIndexed { i, s -> base.putIfAbsent(s.id, s to (0.65 - i * 0.03).coerceAtLeast(0.2)) }

        val recent = store.history.take(40).map { it.id }
        val recentKeys = store.history.take(40).map { titleKey(it) }.toSet()
        val favIds = store.favs.map { it.id }.toSet()
        val favArtists = store.favs.map { normArtist(it.artist) }.toSet()
        val seen = HashSet<String>().apply { add(titleKey(seed)) }
        val seedLow = seed.title.lowercase()

        val cands = ArrayList<Cand>()
        for ((id, p) in base) {
            val s = p.first
            if (id == seed.id || id in exclude) continue
            if (s.durationSec !in 60..660) continue
            val t = s.title.lowercase()
            if (banned.any { it in t }) continue
            val k = titleKey(s)
            if (!seen.add(k)) continue
            val artist = normArtist(s.artist)
            var sc = p.second
            if (lowPriority.any { it in t } && lowPriority.none { it in seedLow }) sc -= 0.3
            val ri = recent.indexOf(id)
            if (ri >= 0) sc -= 1.2 - ri * 0.02
            else if (k in recentKeys) sc -= 0.8
            sc -= minOf(store.skipCount(id), 3) * 0.4
            sc -= minOf(store.artistSkips(artist), 5) * 0.08
            if (id in favIds) sc += 0.35 else if (artist in favArtists) sc += 0.1
            sc += Random.nextDouble() * 0.15 // variasi biar nggak selalu urutan yang sama
            if (sc > 0.0) cands += Cand(s, sc, artist)
        }

        val pool = cands.sortedByDescending { it.score }.toMutableList()
        val out = ArrayList<Song>()
        val perArtist = HashMap<String, Int>()
        val cap = maxOf(2, count / 4)
        var prev = seedArtist
        while (out.size < count && pool.isNotEmpty()) {
            val pick = pool.firstOrNull { it.artist != prev && (perArtist[it.artist] ?: 0) < cap }
                ?: pool.firstOrNull { (perArtist[it.artist] ?: 0) < cap }
                ?: break
            pool.remove(pick)
            out += pick.song
            perArtist[pick.artist] = (perArtist[pick.artist] ?: 0) + 1
            prev = pick.artist
        }
        return out
    }
}
