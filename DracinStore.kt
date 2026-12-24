package com.lexiaa.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

const val DRACIN_PREFS = "lexiaa_dracin"

/** Posisi tonton terakhir satu drama: episode ke berapa + detik ke berapa */
data class DProgress(val index: Int, val posMs: Long, val at: Long)

/** Drama tersimpan, riwayat, dan posisi tonton. Ikut disinkron lewat Account. */
class DracinStore private constructor(ctx: Context) {
    companion object {
        @Volatile private var inst: DracinStore? = null
        fun get(ctx: Context): DracinStore = inst ?: synchronized(this) { inst ?: DracinStore(ctx.applicationContext).also { inst = it } }
    }

    private val sp = ctx.getSharedPreferences(DRACIN_PREFS, Context.MODE_PRIVATE)
    val saved = mutableStateListOf<Drama>()
    val history = mutableStateListOf<Drama>()
    private val progress = HashMap<String, DProgress>()
    private var tick by mutableIntStateOf(0)

    init { loadData() }

    fun reload() { saved.clear(); history.clear(); progress.clear(); loadData(); tick++ }

    private fun loadData() {
        load("dc_saved", saved)
        load("dc_hist", history)
        runCatching {
            val o = JSONObject(sp.getString("dc_prog", "{}") ?: "{}")
            o.keys().forEach { k ->
                val v = o.getJSONObject(k)
                progress[k] = DProgress(v.optInt("e"), v.optLong("p"), v.optLong("at"))
            }
        }
    }

    private fun load(key: String, into: MutableList<Drama>) {
        runCatching {
            val a = JSONArray(sp.getString(key, "[]") ?: "[]")
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                into.add(Drama(o.getString("id"), o.optString("t"), o.optString("c").ifBlank { null }, o.optString("d"), o.optString("u"), o.optInt("n")))
            }
        }
    }

    private fun save(key: String, list: List<Drama>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("t", it.title).put("c", it.cover ?: "").put("d", it.intro.take(600)).put("u", it.url).put("n", it.epCount)) }
        sp.edit().putString(key, a.toString()).apply()
    }

    fun isSaved(id: String) = saved.any { it.id == id }

    fun toggleSaved(d: Drama) {
        val i = saved.indexOfFirst { it.id == d.id }
        if (i >= 0) saved.removeAt(i) else saved.add(0, d)
        save("dc_saved", saved)
    }

    fun progressOf(id: String): DProgress? { tick; return progress[id] }

    /** Dipanggil pemutar: saat episode dibuka, lalu berkala selama diputar */
    fun setProgress(d: Drama, index: Int, posMs: Long) {
        progress[d.id] = DProgress(index, posMs, System.currentTimeMillis())
        if (history.firstOrNull()?.id != d.id) {
            history.removeAll { it.id == d.id }
            history.add(0, d)
            while (history.size > 60) history.removeAt(history.lastIndex)
            save("dc_hist", history)
        }
        val o = JSONObject()
        progress.entries.sortedByDescending { it.value.at }.take(120).forEach { (k, v) ->
            o.put(k, JSONObject().put("e", v.index).put("p", v.posMs).put("at", v.at))
        }
        sp.edit().putString("dc_prog", o.toString()).apply()
        tick++
    }

    fun clearHistory() {
        history.clear(); progress.clear()
        sp.edit().remove("dc_hist").remove("dc_prog").apply()
        tick++
    }
}
