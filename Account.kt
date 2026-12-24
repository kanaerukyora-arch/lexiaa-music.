package com.lexiaa.music

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Akun Lexiaa: login pakai Google (Firebase Auth) + sinkron data ke Firestore.
 *
 * Cara kerjanya: semua data app memang sudah disimpan sebagai teks JSON di SharedPreferences
 * (Store, MangaStore, AnimeStore, NovelStore, DracinStore, AiChat, YouTube). Akun ini cuma "nguping" perubahan key-key itu,
 * lalu mengirim isinya ke Firestore: users/{uid}/data/{nama}. Jadi kode layar lain nggak perlu diubah.
 * Firestore diakses lewat REST API (OkHttp) + token login Firebase, bukan SDK Firestore:
 * SDK Firestore bentrok sama protobuf dari NewPipeExtractor, dan versi barunya butuh Kotlin 2.3+.
 *
 * - Pertama kali login di HP ini: data HP + data cloud DIGABUNG (nggak ada yang hilang).
 * - Setelah itu: tiap key pakai yang paling baru (HP vs cloud), dicek tiap app dibuka.
 * - Tanpa login: app jalan normal, data cuma di HP.
 * Tidak disinkron: file unduhan (lagu, video, stiker), cache, dan setelan khusus HP (lihat SETTING_KEYS).
 */
object Account {
    /**
     * LIST/STRSET/MAXMAP/PROG = satu key berisi teks JSON.
     * RECENT = daftar teks yang urutannya "terbaru dulu". LATEST = satu teks, ambil yang terbaru.
     * Sisanya = gabungan banyak key dalam satu file SharedPreferences (key = "*"):
     * SETTINGS (pengaturan), NUMMAP (progres berupa angka), CHAT (obrolan AI).
     */
    private enum class Kind { LIST, STRSET, MAXMAP, PROG, RECENT, LATEST, SETTINGS, NUMMAP, CHAT }

    /** doc = nama dokumen di Firestore, file+key = lokasi di SharedPreferences */
    private class Item(
        val doc: String, val file: String, val key: String, val kind: Kind, val idField: String = "id", val cap: Int = 0,
        val include: (String) -> Boolean = { true },   // dipakai item gabungan (key = "*")
    )

    /** Pengaturan yang ikut akun. Sengaja TIDAK ikut: posisi tombol melayang, performa HP, saklar Mode Game
     *  (butuh izin di HP itu), dan konfirmasi 18+ (harus dikonfirmasi lagi di tiap HP). */
    private val SETTING_KEYS = setOf(
        KEY_AUDIO_MODE, KEY_VIDEO_H, "app_lang", "app_theme", "play_speed", "sound_style", "notify_update",
        "set_keep_on", "set_lyric_font", "set_karaoke", "set_big_lyrics", "set_tr_lyrics", "set_wifi_dl",
        "fx_eq", "fx_gains", "fx_bass", "fx_mode", "fx_rot", "fx_vol", "fx_mine",
        GameMode.KEY_GAMES, GameMode.KEY_HUD, GameMode.KEY_AUTOBOOST,
        "yt_hist_on", "yt_q_on",
        "mg_lang", "mg_mode", "mg_saver", "mg_kind", "mg_dj_api", "mg_dj_site", "mg_dj_tap", "mg_dj_kd", "mg_dj_area", "mg_dj_type",
        "an_src", "an_quality", "an_autonext",
    )

    private fun isSetting(k: String): Boolean =
        k in SETTING_KEYS || (k.startsWith("an_en_") && AnimeHub.byId(k.removePrefix("an_en_"))?.adult == false)

    private const val NOVEL = "lexiaa_novel"
    private val ITEMS = listOf(
        // musik
        Item("music_favs", PREFS_NAME, "favs", Kind.LIST),
        Item("music_history", PREFS_NAME, "history", Kind.LIST, cap = 200),
        Item("music_playlists", PREFS_NAME, "playlists", Kind.LIST),
        Item("music_albums", PREFS_NAME, "saved_albums", Kind.LIST, idField = "l"),
        Item("music_followed", PREFS_NAME, "followed", Kind.STRSET),
        Item("music_plays", PREFS_NAME, "plays", Kind.MAXMAP),
        Item("music_skips", PREFS_NAME, "skips", Kind.MAXMAP),
        Item("music_askips", PREFS_NAME, "askips", Kind.MAXMAP),
        // manga
        Item("manga_lib", PREFS_NAME, "mg_lib", Kind.LIST),
        Item("manga_hist", PREFS_NAME, "mg_hist", Kind.LIST, cap = 60),
        Item("manga_prog", PREFS_NAME, "mg_prog", Kind.PROG),
        Item("manga_read", PREFS_NAME, "mg_read", Kind.STRSET, cap = 3000),
        // anime
        Item("anime_lib", PREFS_NAME, "an_lib", Kind.LIST),
        Item("anime_hist", PREFS_NAME, "an_hist", Kind.LIST, cap = 60),
        Item("anime_prog", PREFS_NAME, "an_prog", Kind.PROG),
        Item("anime_watched", PREFS_NAME, "an_watched", Kind.STRSET, cap = 2000),
        // novel
        Item("novel_saved", NOVEL, "saved", Kind.LIST),
        Item("novel_history", NOVEL, "history", Kind.LIST, cap = 60),
        Item("novel_prog", "lexiaa_novel_progress", "*", Kind.NUMMAP),
        Item("novel_reader", "lexiaa_novel_reader", "*", Kind.SETTINGS),
        // youtube
        Item("yt_history", PREFS_NAME, "yt_watch_hist", Kind.LIST, cap = 50),
        Item("yt_liked", PREFS_NAME, "yt_liked", Kind.LIST),
        Item("yt_queries", PREFS_NAME, "yt_search_hist", Kind.RECENT, cap = 15),
        // dracin
        Item("dracin_saved", DRACIN_PREFS, "dc_saved", Kind.LIST),
        Item("dracin_hist", DRACIN_PREFS, "dc_hist", Kind.LIST, cap = 60),
        Item("dracin_prog", DRACIN_PREFS, "dc_prog", Kind.PROG),
        // musik (lanjutan)
        Item("music_search_picks", PREFS_NAME, "search_picks", Kind.LIST, cap = 30),
        Item("music_resume", PREFS_NAME, "resume_state", Kind.LATEST),
        // obrolan AI & pengaturan
        Item("ai_chats", "lexai", "*", Kind.CHAT, include = { it != "session" && it != "msgs" }),
        Item("settings", PREFS_NAME, "*", Kind.SETTINGS, include = ::isSetting),
    )

    /** Data yang berubah terus selama muter/nonton: cukup dikirim semenit sekali biar kuota Firestore hemat */
    private val SLOW_DOCS = setOf("music_resume", "anime_prog", "dracin_prog", "manga_prog")
    private val slowSentAt = HashMap<String, Long>()

    private const val PART = 250_000   // Firestore maks 1 MB per dokumen, data besar dipecah

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var app: Context
    private lateinit var meta: SharedPreferences          // waktu ubah tiap key + uid terakhir yang sinkron
    private val prefs = HashMap<String, SharedPreferences>()
    private val lastSent = HashMap<String, String>()      // isi terakhir yang sudah sama dengan cloud
    private val dirty = HashSet<String>()
    private var flushJob: Job? = null
    private var started = false

    var uid by mutableStateOf<String?>(null); private set
    var name by mutableStateOf<String?>(null); private set
    var email by mutableStateOf<String?>(null); private set
    var photo by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    /** Pesan kecil di kartu akun (status sinkron / error). null = kosong. */
    var status by mutableStateOf<String?>(null); private set

    // dipegang kuat di sini: SharedPreferences cuma nyimpen listener sebagai weak reference
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
        if (key == null) return@OnSharedPreferenceChangeListener
        val item = ITEMS.firstOrNull { prefs[it.file] === sp && (it.key == key || (it.key == "*" && it.include(key))) }
            ?: return@OnSharedPreferenceChangeListener
        if (lastSent[item.doc] == read(item)) return@OnSharedPreferenceChangeListener
        meta.edit().putLong("at_" + item.doc, System.currentTimeMillis()).apply()
        if (uid == null) return@OnSharedPreferenceChangeListener
        dirty.add(item.doc)
        schedule()
    }

    /** Kumpulin perubahan beruntun, kirim sekali. Jadwal yang sudah ada nggak diundur,
     *  jadi data yang berubah terus (posisi tonton) tetap terkirim. */
    private fun schedule() {
        if (flushJob?.isActive == true) return
        flushJob = scope.launch {
            delay(10_000)
            flushJob = null   // perubahan selama mengirim dijadwalkan lagi
            flush()
        }
    }

    fun init(ctx: Context) {
        if (started) return
        started = true
        app = ctx.applicationContext
        meta = app.getSharedPreferences("lexiaa_sync", Context.MODE_PRIVATE)
        ITEMS.map { it.file }.distinct().forEach { f ->
            val sp = app.getSharedPreferences(f, Context.MODE_PRIVATE)
            prefs[f] = sp
            sp.registerOnSharedPreferenceChangeListener(listener)
        }
        val u = runCatching { auth.currentUser }.getOrNull()
        setUser(u)
        if (u != null) lastForeground = System.currentTimeMillis() // sinkron awal di bawah, onResume nggak perlu dobel
        if (u != null) scope.launch { sync(merge = meta.getString("uid", null) != u.uid) }
    }

    private fun setUser(u: FirebaseUser?) {
        uid = u?.uid; name = u?.displayName; email = u?.email; photo = u?.photoUrl?.toString()
    }

    // ------------------------------------------------------------------ login / keluar

    fun signIn(activity: Activity) {
        if (busy) return
        val webId = app.resources.getIdentifier("default_web_client_id", "string", app.packageName)
        if (webId == 0) {
            status = tx("Login Google belum aktif. Aktifkan Google di Firebase Authentication, lalu ganti google-services.json.")
            return
        }
        scope.launch {
            busy = true; status = null
            try {
                val option = GetSignInWithGoogleOption.Builder(app.getString(webId)).build()
                val req = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val cred = CredentialManager.create(activity).getCredential(activity, req).credential
                if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    val user = auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await().user
                    setUser(user)
                    if (user != null) sync(merge = meta.getString("uid", null) != user.uid)
                } else status = tx("Login gagal")
            } catch (e: GetCredentialCancellationException) {
                status = null // user nutup pilihan akun
            } catch (e: Exception) {
                status = tx("Login gagal") + ": " + (e.message ?: e.javaClass.simpleName)
            } finally {
                busy = false
            }
        }
    }

    /** Keluar. Data tetap ada di HP ini; cloud tidak dihapus. */
    fun signOut() {
        Room.onSignOut() // keluar dari sesi room (kalau lagi di room)
        scope.launch {
            flushJob?.cancel()
            flush(force = true) // kirim perubahan terakhir dulu
            auth.signOut()
            runCatching { CredentialManager.create(app).clearCredentialState(ClearCredentialStateRequest()) }
            meta.edit().remove("uid").apply()
            lastSent.clear(); dirty.clear()
            setUser(null); status = null
        }
    }

    private var lastForeground = 0L
    /** Tiap app dibuka lagi: ambil perubahan dari perangkat/app lain (mis. Doujinku) */
    fun onForeground() {
        val now = System.currentTimeMillis()
        if (!started || uid == null || busy || now - lastForeground < 10_000) return
        lastForeground = now
        busy = true
        scope.launch { sync(merge = meta.getString("uid", null) != uid) }
    }

    /** Ditinggal: kirim sisa perubahan sekarang juga */
    fun onBackground() {
        if (!started || uid == null || busy) return
        scope.launch { flushJob?.cancel(); flush(force = true) }
    }

    fun syncNow() {
        if (busy || uid == null) return
        scope.launch { flushJob?.cancel(); flush(force = true); sync(merge = false) }
    }

    // ------------------------------------------------------------------ sinkron

    private fun base(u: String) =
        "https://firestore.googleapis.com/v1/projects/${FirebaseApp.getInstance().options.projectId}/databases/(default)/documents/users/$u/data"

    private suspend fun token(): String? = auth.currentUser?.getIdToken(false)?.await()?.token

    /** Ambil semua dokumen users/{uid}/data → nama → (isi, waktu ubah) */
    private suspend fun fetchAll(u: String): Map<String, Pair<String, Long>> = withContext(Dispatchers.IO) {
        val t = token() ?: throw IOException("belum login")
        val raw = HashMap<String, Triple<String, Long, Int>>() // nama -> (isi, waktu, jumlah pecahan)
        var page: String? = null
        do {
            val url = base(u) + "?pageSize=100" + (page?.let { "&pageToken=" + URLEncoder.encode(it, "UTF-8") } ?: "")
            page = null
            val req = Request.Builder().url(url).header("Authorization", "Bearer $t").build()
            http.newCall(req).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}: ${body.take(200)}")
                val j = JSONObject(body.ifBlank { "{}" })
                val docs = j.optJSONArray("documents")
                if (docs != null) for (i in 0 until docs.length()) {
                    val d = docs.getJSONObject(i)
                    val f = d.optJSONObject("fields") ?: continue
                    val v = f.optJSONObject("v")?.optString("stringValue", "") ?: ""
                    val at = f.optJSONObject("at")?.optString("integerValue", "0")?.toLongOrNull() ?: 0L
                    val n = f.optJSONObject("n")?.optString("integerValue", "1")?.toIntOrNull() ?: 1
                    raw[d.getString("name").substringAfterLast('/')] = Triple(v, at, n)
                }
                page = j.optString("nextPageToken").ifEmpty { null }
            }
        } while (page != null)
        // satukan pecahan; kalau ada pecahan hilang/beda versi, dokumen itu ditandai rusak (waktu = -1)
        val out = HashMap<String, Pair<String, Long>>()
        for ((name, d) in raw) {
            if ('~' in name) continue
            val (first, at, n) = d
            val parts = (1 until n).map { raw["$name~$it"] }
            out[name] = if (parts.any { it == null || it.second != at }) Pair("", -1L)
            else Pair(first + parts.joinToString("") { it!!.first }, at)
        }
        out
    }

    private fun split(v: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < v.length) {
            var end = minOf(i + PART, v.length)
            if (end < v.length && Character.isHighSurrogate(v[end - 1])) end-- // jangan belah emoji
            out.add(v.substring(i, end))
            i = end
        }
        return if (out.isEmpty()) listOf("") else out
    }

    /** Tulis satu data (buat baru atau timpa). Pecahan dulu, dokumen utama terakhir. true = berhasil. */
    private suspend fun put(u: String, item: Item, v: String, at: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val t = token() ?: return@runCatching false
            val parts = split(v)
            (parts.indices.reversed()).all { i ->
                val fields = JSONObject()
                    .put("v", JSONObject().put("stringValue", parts[i]))
                    .put("at", JSONObject().put("integerValue", at.toString()))
                if (i == 0) fields.put("n", JSONObject().put("integerValue", parts.size.toString()))
                val name = if (i == 0) item.doc else item.doc + "~" + i
                val req = Request.Builder().url(base(u) + "/" + name)
                    .header("Authorization", "Bearer $t")
                    .patch(JSONObject().put("fields", fields).toString().toRequestBody(jsonType))
                    .build()
                http.newCall(req).execute().use { it.isSuccessful }
            }
        }.getOrDefault(false)
    }

    private fun read(item: Item): String {
        val sp = prefs[item.file] ?: return ""
        return if (item.key == "*") encode(sp.all.filterKeys(item.include)) else sp.getString(item.key, null) ?: ""
    }

    /** Banyak key -> satu teks JSON: {"key": ["tipe", nilai]}. Urutan key tetap biar bisa dibandingkan. */
    private fun encode(all: Map<String, Any?>): String {
        if (all.isEmpty()) return ""
        val o = JSONObject()
        all.keys.sorted().forEach { k ->
            val (type, value) = when (val v = all[k]) {
                is String -> "s" to v
                is Int -> "i" to v
                is Long -> "l" to v
                is Boolean -> "b" to v
                is Float -> "f" to v.toString()
                is Set<*> -> "ss" to JSONArray(v.map { it.toString() }.sorted())
                else -> return@forEach
            }
            o.put(k, JSONArray().put(type).put(value))
        }
        return o.toString()
    }

    private fun SharedPreferences.Editor.decode(k: String, a: JSONArray) {
        when (a.getString(0)) {
            "s" -> putString(k, a.getString(1))
            "i" -> putInt(k, a.getInt(1))
            "l" -> putLong(k, a.getLong(1))
            "b" -> putBoolean(k, a.getBoolean(1))
            "f" -> putFloat(k, a.getString(1).toFloat())
            "ss" -> a.getJSONArray(1).let { s -> putStringSet(k, (0 until s.length()).map { s.getString(it) }.toSet()) }
        }
    }

    /** Tulis ke HP tanpa memicu upload balik (lastSent diisi dulu, listener jadi diam) */
    private fun write(item: Item, v: String) {
        lastSent[item.doc] = v
        val sp = prefs[item.file] ?: return
        val e = sp.edit()
        if (item.key == "*") {
            val o = if (v.isEmpty()) JSONObject() else JSONObject(v)
            sp.all.keys.filter { item.include(it) && !o.has(it) }.forEach { e.remove(it) }
            o.keys().forEach { k -> if (item.include(k)) e.decode(k, o.getJSONArray(k)) }
        } else if (v.isEmpty()) e.remove(item.key) else e.putString(item.key, v)
        e.commit()
    }

    /** Kirim ke cloud. Kalau gagal (offline), ditandai buat dicoba lagi di sinkron berikutnya. */
    private suspend fun upload(u: String, item: Item, v: String): Boolean {
        val at = meta.getLong("at_" + item.doc, 0L).takeIf { it > 0 }
            ?: System.currentTimeMillis().also { meta.edit().putLong("at_" + item.doc, it).apply() }
        val ok = put(u, item, v, at)
        if (ok) lastSent[item.doc] = v else dirty.add(item.doc)
        return ok
    }

    /** force = kirim semuanya sekarang (keluar akun / tombol Sinkronkan) */
    private suspend fun flush(force: Boolean = false) {
        val u = uid ?: return
        val now = System.currentTimeMillis()
        val docs = dirty.filter { force || it !in SLOW_DOCS || now - (slowSentAt[it] ?: 0L) >= 60_000 }
        dirty.removeAll(docs.toSet())
        val deferred = dirty.isNotEmpty()
        docs.forEach { d ->
            if (d in SLOW_DOCS) slowSentAt[d] = now
            ITEMS.firstOrNull { it.doc == d }?.let { upload(u, it, read(it)) }
        }
        if (deferred) schedule()
    }

    private suspend fun sync(merge: Boolean) {
        val u = uid ?: return
        busy = true; status = tx("Menyinkronkan…")
        try {
            val cloud = fetchAll(u)
            var changed = false
            var failed = false
            for (item in ITEMS) {
                val local = read(item)
                val localAt = meta.getLong("at_" + item.doc, 0L)
                val c = cloud[item.doc]
                if (c != null && c.second < 0) { // data cloud belum lengkap: jangan hapus punya HP
                    if (local.isNotEmpty() && !upload(u, item, local)) failed = true
                    continue
                }
                val result = when {
                    c == null -> local
                    // belum pernah dilacak di HP ini (mis. jenis data baru setelah update): gabung, jangan timpa
                    merge || (localAt == 0L && local.isNotBlank()) -> mergeValue(item, local, c.first)
                    c.second > localAt -> c.first
                    else -> local
                }
                if (result != local) {
                    val at = if (c != null && result == c.first) c.second else System.currentTimeMillis()
                    meta.edit().putLong("at_" + item.doc, at).apply()
                    write(item, result)
                    changed = true
                }
                if (result == (c?.first ?: "")) lastSent[item.doc] = result
                else if (!upload(u, item, result)) failed = true
            }
            meta.edit().putString("uid", u).apply()
            if (changed) reloadStores()
            status = tx(if (failed) "Gagal sinkron. Cek internet, nanti dicoba lagi." else "Data tersinkron")
        } catch (e: Exception) {
            status = tx("Gagal sinkron. Cek internet, nanti dicoba lagi.")
        } finally {
            busy = false
        }
    }

    private fun reloadStores() {
        Store.get(app).reload()
        MangaStore.get(app).reload()
        AnimeStore.get(app).reload()
        NovelStore.get(app).reload()
        DracinStore.get(app).reload()
        AiChat.get(app).reload()
        AudioFx.reload(app)
    }

    // ------------------------------------------------------------------ gabung data HP + cloud

    private fun mergeValue(item: Item, local: String, cloud: String): String {
        if (local.isBlank()) return cloud
        if (cloud.isBlank()) return local
        return runCatching {
            when (item.kind) {
                Kind.RECENT -> {
                    val set = LinkedHashSet<String>()
                    for (src in listOf(JSONArray(local), JSONArray(cloud))) for (i in 0 until src.length()) set.add(src.getString(i))
                    JSONArray(set.toList().take(item.cap)).toString()
                }
                Kind.LATEST -> local
                // pengaturan: akun yang menang (HP baru isinya masih bawaan)
                Kind.SETTINGS -> mergeBundle(local, cloud) { _, _, theirs -> theirs }
                Kind.NUMMAP -> mergeBundle(local, cloud) { _, mine, theirs ->
                    if (mine.optInt(1) >= theirs.optInt(1)) mine else theirs
                }
                Kind.CHAT -> mergeBundle(local, cloud) { k, mine, theirs ->
                    when {
                        k == "convs" -> {
                            val all = LinkedHashMap<String, JSONObject>()
                            for (src in listOf(mine, theirs)) {
                                val a = JSONArray(src.getString(1))
                                for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                                    val old = all[o.getString("id")]
                                    if (old == null || o.optLong("ts") > old.optLong("ts")) all[o.getString("id")] = o
                                }
                            }
                            JSONArray().put("s").put(JSONArray(all.values.sortedByDescending { it.optLong("ts") }.take(30)).toString())
                        }
                        theirs.optString(1).length > mine.optString(1).length -> theirs
                        else -> mine
                    }
                }
                // daftar objek: punya HP duluan, lalu yang cuma ada di cloud
                Kind.LIST -> {
                    val seen = HashSet<String>()
                    val out = JSONArray()
                    for (src in listOf(JSONArray(local), JSONArray(cloud))) for (i in 0 until src.length()) {
                        val o = src.optJSONObject(i) ?: continue
                        val id = o.optString(item.idField)
                        if (id.isEmpty() || seen.add(id)) out.put(o)
                    }
                    if (item.cap > 0 && out.length() > item.cap) JSONArray((0 until item.cap).map { out.get(it) }).toString()
                    else out.toString()
                }
                // daftar teks (chapter dibaca, episode ditonton, artis di-follow)
                Kind.STRSET -> {
                    val set = LinkedHashSet<String>()
                    for (src in listOf(JSONArray(cloud), JSONArray(local))) for (i in 0 until src.length()) set.add(src.getString(i))
                    val l = set.toList()
                    JSONArray(if (item.cap > 0) l.takeLast(item.cap) else l).toString()
                }
                // hitungan putar / skip: ambil yang terbesar
                Kind.MAXMAP -> {
                    val out = JSONObject(cloud)
                    val a = JSONObject(local)
                    a.keys().forEach { k -> out.put(k, maxOf(a.getInt(k), out.optInt(k, 0))) }
                    out.toString()
                }
                // progres baca / tonton: ambil yang paling baru (field "at")
                Kind.PROG -> {
                    val out = JSONObject(cloud)
                    val a = JSONObject(local)
                    a.keys().forEach { k ->
                        val mine = a.getJSONObject(k)
                        val theirs = out.optJSONObject(k)
                        if (theirs == null || mine.optLong("at") >= theirs.optLong("at")) out.put(k, mine)
                    }
                    out.toString()
                }
            }
        }.getOrDefault(local)
    }

    private fun mergeBundle(local: String, cloud: String, pick: (String, JSONArray, JSONArray) -> JSONArray): String {
        val a = JSONObject(local); val b = JSONObject(cloud)
        val keys = (a.keys().asSequence() + b.keys().asSequence()).toSortedSet()
        val out = JSONObject()
        keys.forEach { k ->
            val mine = a.optJSONArray(k); val theirs = b.optJSONArray(k)
            out.put(k, if (mine != null && theirs != null) pick(k, mine, theirs) else mine ?: theirs)
        }
        return out.toString()
    }
}
