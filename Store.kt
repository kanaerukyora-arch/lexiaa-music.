package com.lexiaa.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Playlist(val id: String, val name: String, val songs: List<Song>)

private fun Song.toJson() = JSONObject().put("id", id).put("t", title).put("a", artist)
    .put("u", artUrl ?: "").put("d", durationSec)

private fun JSONObject.toSong() = Song(
    title = getString("t"), artist = getString("a"), id = getString("id"),
    artUrl = optString("u").ifBlank { null }, durationSec = optInt("d")
)

/** Penyimpanan lokal (SharedPreferences, JSON): Favorit, Riwayat, Playlist, dan data skip. Tersimpan permanen. */
class Store(ctx: Context) {
    private val sp = ctx.getSharedPreferences("lexiaa", Context.MODE_PRIVATE)
    val favs = mutableStateListOf<Song>()
    val history = mutableStateListOf<Song>()
    val playlists = mutableStateListOf<Playlist>()

    /** Lagu yang sedang mau ditambahkan ke playlist (memunculkan dialog pilih playlist) */
    var addTarget by mutableStateOf<Song?>(null)

    private val skips = HashMap<String, Int>()
    private val artistSkips = HashMap<String, Int>()

    init {
        loadMap("skips", skips); loadMap("askips", artistSkips)
        favs.addAll(load("favs"))
        history.addAll(load("history"))
        playlists.addAll(loadPlaylists())
    }

    // ---- favorit & riwayat ----
    fun isFav(id: String) = id.isNotEmpty() && favs.any { it.id == id }

    fun toggleFav(s: Song) {
        if (s.id.isEmpty()) return
        val i = favs.indexOfFirst { it.id == s.id }
        if (i >= 0) favs.removeAt(i) else favs.add(0, s)
        save("favs", favs)
    }

    fun addHistory(s: Song) {
        if (s.id.isEmpty()) return
        history.removeAll { it.id == s.id }
        history.add(0, s)
        while (history.size > 200) history.removeAt(history.lastIndex)
        save("history", history)
    }

    fun clearHistory() { history.clear(); save("history", history) }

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
