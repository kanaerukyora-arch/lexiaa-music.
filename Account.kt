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
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/**
 * Akun Lexiaa: login pakai Google (Firebase Auth) + sinkron data ke Firestore.
 *
 * Cara kerjanya: semua data app memang sudah disimpan sebagai teks JSON di SharedPreferences
 * (Store, MangaStore, AnimeStore, NovelStore). Akun ini cuma "nguping" perubahan key-key itu,
 * lalu mengirim isinya ke Firestore: users/{uid}/data/{nama}. Jadi kode layar lain nggak perlu diubah.
 *
 * - Pertama kali login di HP ini: data HP + data cloud DIGABUNG (nggak ada yang hilang).
 * - Setelah itu: tiap key pakai yang paling baru (HP vs cloud), dicek tiap app dibuka.
 * - Tanpa login: app jalan normal, data cuma di HP.
 * Tidak disinkron: file lagu unduhan, cache, pengaturan, dan streak.
 */
object Account {
    private enum class Kind { LIST, STRSET, MAXMAP, PROG }

    /** doc = nama dokumen di Firestore, file+key = lokasi di SharedPreferences */
    private class Item(val doc: String, val file: String, val key: String, val kind: Kind, val idField: String = "id", val cap: Int = 0)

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
    )

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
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
        val item = ITEMS.firstOrNull { it.key == key && prefs[it.file] === sp } ?: return@OnSharedPreferenceChangeListener
        val v = sp.getString(key, null) ?: ""
        if (lastSent[item.doc] == v) return@OnSharedPreferenceChangeListener
        meta.edit().putLong("at_" + item.doc, System.currentTimeMillis()).apply()
        if (uid == null) return@OnSharedPreferenceChangeListener
        dirty.add(item.doc)
        flushJob?.cancel()
        flushJob = scope.launch { delay(4000); flush() } // kumpulin perubahan beruntun, kirim sekali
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
        scope.launch {
            flushJob?.cancel()
            flush() // kirim perubahan terakhir dulu
            auth.signOut()
            runCatching { CredentialManager.create(app).clearCredentialState(ClearCredentialStateRequest()) }
            meta.edit().remove("uid").apply()
            lastSent.clear(); dirty.clear()
            setUser(null); status = null
        }
    }

    fun syncNow() {
        if (busy || uid == null) return
        scope.launch { flushJob?.cancel(); flush(); sync(merge = false) }
    }

    // ------------------------------------------------------------------ sinkron

    private fun ref(u: String, item: Item) =
        db.collection("users").document(u).collection("data").document(item.doc)

    private fun read(item: Item) = prefs[item.file]?.getString(item.key, null) ?: ""

    /** Tulis ke HP tanpa memicu upload balik (lastSent diisi dulu, listener jadi diam) */
    private fun write(item: Item, v: String) {
        lastSent[item.doc] = v
        val e = prefs[item.file]?.edit() ?: return
        if (v.isEmpty()) e.remove(item.key) else e.putString(item.key, v)
        e.commit()
    }

    /** Firestore menyimpan antrean tulis sendiri kalau offline, jadi nggak perlu ditunggu */
    private fun upload(u: String, item: Item, v: String) {
        val at = meta.getLong("at_" + item.doc, 0L).takeIf { it > 0 } ?: System.currentTimeMillis()
        ref(u, item).set(mapOf("v" to v, "at" to at))
        lastSent[item.doc] = v
    }

    private fun flush() {
        val u = uid ?: return
        val docs = dirty.toList(); dirty.clear()
        docs.forEach { d -> ITEMS.firstOrNull { it.doc == d }?.let { upload(u, it, read(it)) } }
    }

    private suspend fun sync(merge: Boolean) {
        val u = uid ?: return
        busy = true; status = tx("Menyinkronkan…")
        try {
            val snap = withTimeout(20_000) { db.collection("users").document(u).collection("data").get().await() }
            val cloud = snap.documents.associate { it.id to Pair(it.getString("v") ?: "", it.getLong("at") ?: 0L) }
            var changed = false
            for (item in ITEMS) {
                val local = read(item)
                val localAt = meta.getLong("at_" + item.doc, 0L)
                val c = cloud[item.doc]
                val result = when {
                    c == null -> local
                    merge -> mergeValue(item, local, c.first)
                    c.second > localAt -> c.first
                    else -> local
                }
                if (result != local) {
                    val at = if (c != null && result == c.first) c.second else System.currentTimeMillis()
                    meta.edit().putLong("at_" + item.doc, at).apply()
                    write(item, result)
                    changed = true
                }
                if (result != (c?.first ?: "")) upload(u, item, result) else lastSent[item.doc] = result
            }
            meta.edit().putString("uid", u).apply()
            if (changed) reloadStores()
            status = tx("Data tersinkron")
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
    }

    // ------------------------------------------------------------------ gabung data HP + cloud

    private fun mergeValue(item: Item, local: String, cloud: String): String {
        if (local.isBlank()) return cloud
        if (cloud.isBlank()) return local
        return runCatching {
            when (item.kind) {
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
}
