package com.lexiaa.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

private const val DAY_MS = 24L * 60 * 60 * 1000
private const val MAX_RECOVERY = 3

data class Playlist(val id: String, val name: String, val songs: List<Song>)

private fun Song.toJson() = JSONObject().put("id", id).put("t", title).put("a", artist)
    .put("u", artUrl ?: "").put("d", durationSec)

private fun JSONObject.toSong() = Song(
    title = getString("t"), artist = getString("a"), id = getString("id"),
    artUrl = optString("u").ifBlank { null }, durationSec = optInt("d")
)

/** Penyimpanan lokal (SharedPreferences, JSON): Favorit, Riwayat, Playlist, dan data skip. Tersimpan permanen. */
class Store private constructor(ctx: Context) {
    companion object {
        @Volatile private var inst: Store? = null
        /** Satu instance dipakai bareng oleh layar aplikasi dan PlaybackService (tombol love di notifikasi) */
        fun get(ctx: Context): Store = inst ?: synchronized(this) { inst ?: Store(ctx.applicationContext).also { inst = it } }
    }

    private val appCtx = ctx.applicationContext
    private val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    /** Performa LAGU (kualitas audio): 0 hemat data, 1 standar (bawaan), 2 tinggi */
    var audioMode by mutableIntStateOf(sp.getInt(KEY_AUDIO_MODE, 1).coerceIn(0, 2)); private set
    fun chooseAudioMode(m: Int) { audioMode = m; sp.edit().putInt(KEY_AUDIO_MODE, m).apply() }

    /** Performa APLIKASI (animasi & efek): 0 rendah, 1 standar (bawaan), 2 tinggi.
     *  Pengguna lama: nilai awalnya ikut pilihan lama biar perilakunya nggak berubah. */
    var appMode by mutableIntStateOf(sp.getInt(KEY_APP_PERF, sp.getInt(KEY_AUDIO_MODE, 1)).coerceIn(0, 2)); private set
    fun chooseAppMode(m: Int) { appMode = m; Perf.mode = m; sp.edit().putInt(KEY_APP_PERF, m).apply() }
    init { Perf.mode = appMode; Lang.load(sp); AppTheme.load(sp) }

    /** Mode Game: saklar + game yang dipantau */
    var gameMode by mutableStateOf(sp.getBoolean(GameMode.KEY_ON, false)); private set
    fun chooseGameMode(on: Boolean) { gameMode = on; sp.edit().putBoolean(GameMode.KEY_ON, on).apply() }
    /** Pengaturan pemutar / lirik / unduhan */
    var keepScreenOn by mutableStateOf(sp.getBoolean("set_keep_on", false)); private set
    fun chooseKeepScreenOn(on: Boolean) { keepScreenOn = on; sp.edit().putBoolean("set_keep_on", on).apply() }
    var lyricFont by mutableStateOf(sp.getInt("set_lyric_font", 0).coerceIn(0, 5)); private set
    fun chooseLyricFont(i: Int) { lyricFont = i; sp.edit().putInt("set_lyric_font", i).apply() }
    var lyricKaraoke by mutableStateOf(sp.getBoolean("set_karaoke", false)); private set
    fun chooseLyricKaraoke(on: Boolean) { lyricKaraoke = on; sp.edit().putBoolean("set_karaoke", on).apply() }
    var bigLyrics by mutableStateOf(sp.getBoolean("set_big_lyrics", true)); private set
    fun chooseBigLyrics(on: Boolean) { bigLyrics = on; sp.edit().putBoolean("set_big_lyrics", on).apply() }
    var coverMotion by mutableStateOf(sp.getBoolean("set_cover_motion", false)); private set
    fun chooseCoverMotion(on: Boolean) { coverMotion = on; sp.edit().putBoolean("set_cover_motion", on).apply() }
    var translateLyrics by mutableStateOf(sp.getBoolean("set_tr_lyrics", true)); private set
    fun chooseTranslateLyrics(on: Boolean) { translateLyrics = on; sp.edit().putBoolean("set_tr_lyrics", on).apply() }
    var wifiOnlyDl by mutableStateOf(sp.getBoolean("set_wifi_dl", false)); private set
    fun chooseWifiOnlyDl(on: Boolean) { wifiOnlyDl = on; sp.edit().putBoolean("set_wifi_dl", on).apply() }

    val gameSel = mutableStateListOf<String>().apply {
        addAll(sp.getStringSet(GameMode.KEY_GAMES, null) ?: setOf("Mobile Legends"))
    }
    fun toggleGame(name: String) {
        if (name in gameSel) gameSel.remove(name) else gameSel.add(name)
        sp.edit().putStringSet(GameMode.KEY_GAMES, gameSel.toSet()).apply()
    }

    val favs = mutableStateListOf<Song>()
    val history = mutableStateListOf<Song>()
    val playlists = mutableStateListOf<Playlist>()
    /** Album yang disimpan lewat tombol simpan di halaman album (muncul di Koleksi > Album) */
    val savedAlbums = mutableStateListOf<AlbumInfo>()
    fun isAlbumSaved(url: String) = url.isNotEmpty() && savedAlbums.any { it.url == url }
    fun toggleAlbum(a: AlbumInfo) {
        val i = savedAlbums.indexOfFirst { it.url == a.url }
        if (i >= 0) savedAlbums.removeAt(i) else savedAlbums.add(0, a)
        val arr = JSONArray()
        savedAlbums.forEach { arr.put(JSONObject().put("t", it.title).put("a", it.artist).put("u", it.thumb ?: "").put("l", it.url)) }
        sp.edit().putString("saved_albums", arr.toString()).apply()
    }

    /** Semua lagu yang tersimpan: disukai + diunduh + isi playlist (tanpa duplikat, urut judul) */
    fun allSavedSongs(): List<Song> =
        (favs.toList() + downloads.toList() + playlists.flatMap { it.songs }).filter { it.id.isNotEmpty() }
            .distinctBy { it.id }.sortedBy { it.title.lowercase() }

    /** Sama, tapi urutan "terakhir ditambahkan" (disukai, lalu unduhan, lalu isi playlist) */
    fun allSavedSongsRecent(): List<Song> =
        (favs.toList() + downloads.toList() + playlists.flatMap { it.songs }).filter { it.id.isNotEmpty() }
            .distinctBy { it.id }

    /** Lagu yang dipilih dari hasil pencarian (nongol di halaman Cari pas kolom masih kosong) */
    val searchPicks = mutableStateListOf<Song>()
    /** Artis yang di-follow (jadi bahan rekomendasi Beranda) */
    val followed = mutableStateListOf<String>()

    /** Lagu yang sudah diunduh (file tersimpan privat di dalam aplikasi, bisa diputar offline) */
    val downloads = mutableStateListOf<Song>()
    /** Progres unduhan yang sedang jalan: id lagu -> 0f..1f (negatif = belum diketahui) */
    val dlProgress = mutableStateMapOf<String, Float>()
    fun isDownloaded(id: String) = id.isNotEmpty() && downloads.any { it.id == id }

    fun addDownload(s: Song) {
        downloads.removeAll { it.id == s.id }
        downloads.add(0, s)
        save("downloads", downloads)
    }

    fun removeDownload(id: String) {
        Downloads.file(appCtx, id).delete()
        downloads.removeAll { it.id == id }
        save("downloads", downloads)
    }

    /** Dipanggil tiap Favorit berubah (dipakai PlaybackService buat ngubah ikon love di notifikasi) */
    val favListeners = mutableListOf<() -> Unit>()

    /** Lagu yang sedang mau ditambahkan ke playlist (memunculkan dialog pilih playlist) */
    var addTarget by mutableStateOf<Song?>(null)

    private val skips = HashMap<String, Int>()
    private val artistSkips = HashMap<String, Int>()
    private val plays = HashMap<String, Int>() // id lagu -> berapa kali diputar (buat "Paling sering diputar")

    // ---- streak api ----
    // Aturan: >=3 lagu BERBEDA dalam sehari = hari itu "lolos". Api baru NYALA (biru) di hari ke-3 berturut-turut.
    // Tidak setel lagu 24 jam = api mati. Pemulihan: 3x per minggu (minggu mulai Senin).
    var streak by mutableIntStateOf(0); private set
    var todayCount by mutableIntStateOf(0); private set
    var lostStreak by mutableIntStateOf(0); private set
    var recoveriesUsed by mutableIntStateOf(0); private set
    val recoveriesLeft: Int get() = (MAX_RECOVERY - recoveriesUsed).coerceAtLeast(0)
    private var lastQualDay = -1L
    private var countDay = -1L
    private var lostDay = -1L
    private var recWeek = -1L
    private var lastPlayMs = 0L
    private val todayIds = HashSet<String>()

    init { loadData() }

    /** Muat ulang semua data dari penyimpanan (dipanggil Account setelah data dari cloud masuk) */
    fun reload() {
        favs.clear(); history.clear(); downloads.clear(); playlists.clear(); searchPicks.clear()
        savedAlbums.clear(); followed.clear(); skips.clear(); artistSkips.clear(); plays.clear(); todayIds.clear()
        loadData()
        favListeners.toList().forEach { it() }
    }

    private fun loadData() {
        loadMap("skips", skips); loadMap("askips", artistSkips); loadMap("plays", plays)
        loadStreak()
        favs.addAll(load("favs"))
        history.addAll(load("history"))
        if (plays.isEmpty()) history.forEach { plays[it.id] = 1 } // user lama: riwayat dihitung sekali
        downloads.addAll(load("downloads").filter { Downloads.file(appCtx, it.id).exists() })
        playlists.addAll(loadPlaylists())
        searchPicks.addAll(load("search_picks"))
        try {
            val a = JSONArray(sp.getString("saved_albums", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                savedAlbums.add(AlbumInfo(o.getString("t"), o.optString("a"), o.optString("u").ifBlank { null }, o.getString("l")))
            }
        } catch (e: Exception) { }
        try {
            val a = JSONArray(sp.getString("followed", "[]"))
            for (i in 0 until a.length()) followed.add(a.getString(i))
        } catch (e: Exception) { }
    }

    // ---- streak api ----
    private fun dayOf(ms: Long): Long = (ms + java.util.TimeZone.getDefault().getOffset(ms)) / DAY_MS

    /** Cek hari/minggu baru + api mati. Aman dipanggil berkali-kali. */
    fun refreshStreak() {
        val now = System.currentTimeMillis()
        val day = dayOf(now)
        var changed = false
        if (countDay != day) { countDay = day; todayIds.clear(); todayCount = 0; changed = true }
        val week = (day + 3) / 7 // minggu mulai Senin
        if (recWeek != week) { recWeek = week; recoveriesUsed = 0; changed = true }
        if (streak > 0 && (day - lastQualDay > 1 || now - lastPlayMs > DAY_MS)) {
            lostStreak = streak; lostDay = day; streak = 0; changed = true
        }
        if (lostStreak > 0 && day - lostDay > 3) { lostStreak = 0; changed = true } // pemulihan hangus setelah 3 hari
        if (changed) saveStreak()
    }

    /** Dipanggil tiap lagu baru mulai diputar */
    fun onSongPlayed(id: String) {
        if (id.isEmpty()) return
        refreshStreak()
        val now = System.currentTimeMillis()
        val day = dayOf(now)
        lastPlayMs = now
        todayIds.add(id)
        todayCount = todayIds.size
        if (todayCount >= 3 && lastQualDay != day) {
            streak = if (streak > 0 && lastQualDay == day - 1) streak + 1 else 1
            lastQualDay = day
        }
        saveStreak()
    }

    /** Pulihkan streak yang mati. false kalau tidak ada yang bisa dipulihkan / jatah habis. */
    fun recoverStreak(): Boolean {
        refreshStreak()
        if (lostStreak <= 0 || recoveriesLeft <= 0) return false
        val now = System.currentTimeMillis()
        val day = dayOf(now)
        if (streak > 0) streak += lostStreak
        else { streak = lostStreak; lastQualDay = day - 1; lastPlayMs = now }
        lostStreak = 0
        recoveriesUsed++
        saveStreak()
        return true
    }

    private fun saveStreak() {
        // satu salinan JSON utuh (st_json) supaya Account bisa sinkron streak sebagai satu dokumen
        val js = JSONObject().put("s", streak).put("q", lastQualDay).put("cd", countDay).put("ld", lostDay)
            .put("l", lostStreak).put("w", recWeek).put("u", recoveriesUsed).put("last", lastPlayMs)
            .put("ids", JSONArray(todayIds.toList()))
        sp.edit()
            .putString("st_json", js.toString())
            .putInt("st_streak", streak).putLong("st_qual", lastQualDay).putLong("st_countDay", countDay)
            .putLong("st_lostDay", lostDay).putInt("st_lost", lostStreak).putLong("st_week", recWeek)
            .putInt("st_used", recoveriesUsed).putLong("st_last", lastPlayMs)
            .putString("st_ids", JSONArray(todayIds.toList()).toString())
            .apply()
    }

    private fun loadStreak() {
        val js = sp.getString("st_json", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (js != null) {
            streak = js.optInt("s"); lastQualDay = js.optLong("q", -1L); countDay = js.optLong("cd", -1L)
            lostDay = js.optLong("ld", -1L); lostStreak = js.optInt("l"); recWeek = js.optLong("w", -1L)
            recoveriesUsed = js.optInt("u"); lastPlayMs = js.optLong("last")
            todayIds.clear()
            js.optJSONArray("ids")?.let { a -> for (i in 0 until a.length()) todayIds.add(a.getString(i)) }
            todayCount = todayIds.size
            refreshStreak()
            return
        }
        streak = sp.getInt("st_streak", 0); lastQualDay = sp.getLong("st_qual", -1L)
        countDay = sp.getLong("st_countDay", -1L); lostDay = sp.getLong("st_lostDay", -1L)
        lostStreak = sp.getInt("st_lost", 0); recWeek = sp.getLong("st_week", -1L)
        recoveriesUsed = sp.getInt("st_used", 0); lastPlayMs = sp.getLong("st_last", 0L)
        try {
            val a = JSONArray(sp.getString("st_ids", "[]"))
            for (i in 0 until a.length()) todayIds.add(a.getString(i))
        } catch (e: Exception) { }
        todayCount = todayIds.size
        refreshStreak()
    }

    // ---- favorit & riwayat ----
    fun isFav(id: String) = id.isNotEmpty() && favs.any { it.id == id }

    fun toggleFav(s: Song) {
        if (s.id.isEmpty()) return
        val i = favs.indexOfFirst { it.id == s.id }
        if (i >= 0) favs.removeAt(i) else favs.add(0, s)
        save("favs", favs)
        favListeners.toList().forEach { it() }
    }

    fun addHistory(s: Song) {
        if (s.id.isEmpty()) return
        plays[s.id] = (plays[s.id] ?: 0) + 1
        saveMap("plays", plays)
        history.removeAll { it.id == s.id }
        history.add(0, s)
        while (history.size > 200) history.removeAt(history.lastIndex)
        save("history", history)
    }

    fun playCount(id: String) = plays[id] ?: 0

    /** Lagu yang paling sering diputar (urutan seri = yang paling baru dulu) */
    fun mostPlayed(n: Int): List<Song> =
        history.toList().filter { playCount(it.id) > 0 }.sortedByDescending { playCount(it.id) }.take(n)

    fun clearHistory() { history.clear(); save("history", history) }

    // ---- bekas lagu yang dipilih dari Cari ----
    fun addSearchPick(s: Song) {
        if (s.id.isEmpty()) return
        searchPicks.removeAll { it.id == s.id }
        searchPicks.add(0, s)
        while (searchPicks.size > 30) searchPicks.removeAt(searchPicks.lastIndex)
        save("search_picks", searchPicks)
    }

    fun removeSearchPick(id: String) { searchPicks.removeAll { it.id == id }; save("search_picks", searchPicks) }

    fun clearSearchPicks() { searchPicks.clear(); save("search_picks", searchPicks) }

    // ---- follow artis ----
    fun isFollowing(name: String) = followed.any { normArtist(it) == normArtist(name) }

    fun toggleFollow(name: String) {
        val i = followed.indexOfFirst { normArtist(it) == normArtist(name) }
        if (i >= 0) followed.removeAt(i) else followed.add(0, name)
        sp.edit().putString("followed", JSONArray(followed.toList()).toString()).apply()
    }

    // ---- skip (dipakai Smart Queue) ----
    fun addSkip(s: Song) {
        skips[s.id] = (skips[s.id] ?: 0) + 1
        val a = normArtist(s.artist)
        artistSkips[a] = (artistSkips[a] ?: 0) + 1
        saveMap("skips", skips); saveMap("askips", artistSkips)
    }
    fun skipCount(id: String) = skips[id] ?: 0
    fun artistSkips(artist: String) = artistSkips[artist] ?: 0

    // ---- playlist ----
    fun playlist(id: String) = playlists.firstOrNull { it.id == id }

    fun createPlaylist(name: String, first: Song? = null): Playlist {
        val n = name.trim().ifBlank { "Playlist ${playlists.size + 1}" }
        val p = Playlist(System.currentTimeMillis().toString() + (0..999).random(), n, listOfNotNull(first))
        playlists.add(0, p)
        savePlaylists()
        return p
    }

    /** Bikin playlist langsung berisi banyak lagu (dipakai import Spotify) */
    fun createPlaylistWith(name: String, songs: List<Song>): Playlist {
        val n = name.trim().ifBlank { "Playlist ${playlists.size + 1}" }
        val p = Playlist(System.currentTimeMillis().toString() + (0..999).random(), n, songs.distinctBy { it.id })
        playlists.add(0, p)
        savePlaylists()
        return p
    }

    private fun updatePlaylist(id: String, f: (Playlist) -> Playlist) {
        val i = playlists.indexOfFirst { it.id == id }
        if (i >= 0) { playlists[i] = f(playlists[i]); savePlaylists() }
    }

    fun renamePlaylist(id: String, name: String) = updatePlaylist(id) { it.copy(name = name.trim().ifBlank { it.name }) }

    fun deletePlaylist(id: String) { playlists.removeAll { it.id == id }; savePlaylists() }

    /** false kalau lagu sudah ada di playlist itu */
    fun addToPlaylist(id: String, s: Song): Boolean {
        val p = playlist(id) ?: return false
        if (p.songs.any { it.id == s.id }) return false
        updatePlaylist(id) { it.copy(songs = it.songs + s) }
        return true
    }

    fun removeFromPlaylist(id: String, index: Int) =
        updatePlaylist(id) { p -> p.copy(songs = p.songs.filterIndexed { i, _ -> i != index }) }

    fun moveInPlaylist(id: String, from: Int, to: Int) = updatePlaylist(id) { p ->
        if (from !in p.songs.indices || to !in p.songs.indices) p
        else { val l = p.songs.toMutableList(); l.add(to, l.removeAt(from)); p.copy(songs = l) }
    }

    // ---- simpan / muat ----
    fun save(key: String, list: List<Song>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        sp.edit().putString(key, arr.toString()).apply()
    }

    fun load(key: String): List<Song> = try {
        val arr = JSONArray(sp.getString(key, "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).toSong() }
    } catch (e: Exception) { emptyList() }

    private fun savePlaylists() {
        val arr = JSONArray()
        playlists.forEach { p ->
            val songs = JSONArray(); p.songs.forEach { songs.put(it.toJson()) }
            arr.put(JSONObject().put("id", p.id).put("n", p.name).put("s", songs))
        }
        sp.edit().putString("playlists", arr.toString()).apply()
    }

    private fun loadPlaylists(): List<Playlist> = try {
        val arr = JSONArray(sp.getString("playlists", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val s = o.getJSONArray("s")
            Playlist(o.getString("id"), o.getString("n"), (0 until s.length()).map { j -> s.getJSONObject(j).toSong() })
        }
    } catch (e: Exception) { emptyList() }

    private fun saveMap(key: String, m: Map<String, Int>) {
        val o = JSONObject(); m.forEach { (k, v) -> o.put(k, v) }
        sp.edit().putString(key, o.toString()).apply()
    }

    private fun loadMap(key: String, into: MutableMap<String, Int>) {
        try {
            val o = JSONObject(sp.getString(key, "{}"))
            o.keys().forEach { into[it] = o.getInt(it) }
        } catch (e: Exception) { }
    }
}
