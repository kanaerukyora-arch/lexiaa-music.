package com.lexiaa.music

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/** Penyimpanan lokal: Favorit + Riwayat. Tersimpan permanen (SharedPreferences, format JSON). */
class Store(ctx: Context) {
    private val sp = ctx.getSharedPreferences("lexiaa", Context.MODE_PRIVATE)
    val favs = mutableStateListOf<Song>()
    val history = mutableStateListOf<Song>()

    init {
        favs.addAll(load("favs"))
        history.addAll(load("history"))
    }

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

    private fun save(key: String, list: List<Song>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("t", it.title).put("a", it.artist)
                .put("u", it.artUrl ?: "").put("d", it.durationSec))
        }
        sp.edit().putString(key, arr.toString()).apply()
    }

    private fun load(key: String): List<Song> = try {
        val arr = JSONArray(sp.getString(key, "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Song(title = o.getString("t"), artist = o.getString("a"), id = o.getString("id"),
                artUrl = o.optString("u").ifBlank { null }, durationSec = o.optInt("d"))
        }
    } catch (e: Exception) { emptyList() }
}
