package com.lexiaa.music

import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

// =====================================================================================
//  YanzAPI (yanzapi.my.id) - sumber API KHUSUS STREAM. browsable = false: anime-nya nggak pernah muncul di
//  beranda / cari / genre, jadi nggak ada duplikat dan tampilan nggak berubah. Cuma dipakai AnimeHub waktu nonton
//  (urutan API dulu, scraper cadangan). Kunci: GitHub Secret YANZ_API_KEY; kosong = sumber ini dilewati.
//  API-nya cuma punya endpoint episode per slug, jadi slug dibangun dari judul + nomor episode (kayak Anime-Indo).
// =====================================================================================

object YanzApi {
    private const val BASE = "https://www.yanzapi.my.id/api/anime"
    private const val TTL = 5 * 60_000L // link embed bisa kedaluwarsa
    private val mem = ConcurrentHashMap<String, Pair<Long, String>>()

    val hasKey: Boolean get() = BuildConfig.YANZ_API_KEY.isNotBlank()

    suspend fun episode(slug: String): JSONObject {
        if (!hasKey) throw IOException("YANZ_API_KEY belum dipasang (GitHub Secret)")
        val now = System.currentTimeMillis()
        mem[slug]?.let { (t, b) -> if (now - t < TTL) return JSONObject(b) }
        val url = "$BASE/episode?slug=${enc(slug)}&apikey=${enc(BuildConfig.YANZ_API_KEY.trim())}"
        val body = try { AnimeHttp.get(url, "https://www.yanzapi.my.id/", ttl = 0L) }
        catch (e: CancellationException) { throw e }
        catch (e: IOException) {
            if (e.message?.contains("429") == true) throw IOException("Kuota YanzAPI habis (HTTP 429)")
            throw e
        }
        val json = JSONObject(body)
        if (!json.optBoolean("status", false) || json.optJSONObject("result") == null) throw IOException("Respons YanzAPI tidak berisi episode")
        mem[slug] = now to body
        return json
    }
}

object Yanz : AnimeSource("yanz", "YanzAPI", listOf("www.yanzapi.my.id")) {
    override val browsable = false
    override val metered = true // sumber API: dicoba SEBELUM scraper

    override suspend fun latest(page: Int): List<Anime> = emptyList()
    override suspend fun search(q: String, page: Int): List<Anime> = emptyList()
    override suspend fun detail(a: Anime): Anime = a
    override suspend fun episodes(a: Anime): List<AEpisode> = emptyList()
    override suspend fun streams(ep: AEpisode, a: Anime): List<AStream> = emptyList()

    override suspend fun streamsByTitle(title: String, epNum: String): List<AStream>? {
        if (!YanzApi.hasKey) return emptyList()
        val n = epNum.trim().let { if (it.matches(Regex("\\d+"))) it.trimStart('0').ifBlank { "0" } else it }
        val base = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        if (n.isBlank() || n == "0" || base.isBlank()) return emptyList()
        var lastErr: Exception? = null
        for (slug in listOf("$base-episode-$n-sub-indo", "$base-episode-$n")) {
            val r = try { YanzApi.episode(slug).optJSONObject("result") }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { lastErr = e; if (e.message?.contains("429") == true) throw e; null }
            val player = r?.optJSONObject("player") ?: continue
            val out = ArrayList<AStream>()
            val arr = player.optJSONArray("servers")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val u = o.str("url")
                if (!u.startsWith("http") || VexoApi.junk(u)) continue
                out.add(AStream(o.str("name").ifBlank { "Server ${out.size + 1}" }, u, isDirectUrl(u)))
            }
            if (out.isEmpty()) player.str("default").takeIf { it.startsWith("http") && !VexoApi.junk(it) }?.let { out.add(AStream("Server 1", it, isDirectUrl(it))) }
            AnimeHttp.note("yanz $slug: ${arr?.length() ?: 0} server -> ${out.size} kandidat")
            if (out.isNotEmpty()) return out
        }
        lastErr?.let { throw it }
        return emptyList()
    }
}
