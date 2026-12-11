package com.lexiaa.music

import android.content.Context
import android.net.Uri
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject

/** Simpan antrean + posisi terakhir, biar bisa dilanjut setelah app ditutup dari riwayat. */
object Resume {
    private const val KEY = "resume_state"

    fun save(ctx: Context, p: Player) {
        if (p.mediaItemCount == 0) return
        val list = JSONArray()
        for (i in 0 until p.mediaItemCount) {
            val s = p.getMediaItemAt(i).toSong()
            list.put(JSONObject().put("id", s.id).put("t", s.title).put("a", s.artist).put("u", s.artUrl ?: "").put("d", s.durationSec).put("v", s.video))
        }
        val o = JSONObject().put("q", list).put("i", p.currentMediaItemIndex).put("p", p.currentPosition)
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
    }

    /** Pasang lagi antreannya tanpa muter dan tanpa pakai internet; baru disiapin pas Play dipencet. */
    fun restore(ctx: Context, p: Player) {
        val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY, null) ?: return
        runCatching {
            val o = JSONObject(raw)
            val q = o.getJSONArray("q")
            val items = (0 until q.length()).map { i ->
                val j = q.getJSONObject(i)
                val s = Song(title = j.getString("t"), artist = j.getString("a"), id = j.getString("id"),
                    artUrl = j.optString("u").ifBlank { null }, durationSec = j.optInt("d"), video = j.optBoolean("v"))
                val local = Downloads.file(ctx, s.id)
                val item = s.toItem()
                if (!s.video && local.exists() && local.length() > 0) item.buildUpon().setUri(Uri.fromFile(local)).build() else item
            }
            p.setMediaItems(items, o.getInt("i").coerceIn(0, items.size - 1), o.getLong("p"))
        }
    }
}
