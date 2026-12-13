package com.lexiaa.music

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Room yang lagi dibuka (data dari Firestore: rooms/{id}) */
data class RoomInfo(
    val id: String, val name: String, val host: String, val hostName: String,
    val allowControl: Boolean, val open: Boolean, val created: Long
)

/** Anggota di room. online = baru kirim "masih di sini" dalam ~40 detik terakhir */
data class RoomMember(val uid: String, val name: String, val photo: String?, val online: Boolean)

/** Daftar "Room saya" (users/{uid}/rooms/{id}, privat per akun). pw disimpan di sini biar bisa bagikan QR / masuk lagi tanpa ngetik. */
data class SavedRoom(val id: String, val name: String, val pw: String, val created: Long, val hostName: String, val isHost: Boolean)

/**
 * Dengarkan Bersama.
 *
 * Cara kerja: satu dokumen Firestore (rooms/{id}) menyimpan "status pemutaran" room: antrean, lagu ke-berapa,
 * lagi main/jeda, posisi. Siapa pun yang boleh mengatur (host, atau anggota kalau diizinkan host) menulis status baru;
 * semua anggota mengecek dokumen itu tiap ~3 detik (Firestore diakses lewat REST seperti Account.kt, tanpa SDK)
 * lalu menyamakan pemutarnya. Pemutar tetap PlayerController/PlaybackService yang sama, jadi musik terus jalan
 * di latar belakang walau halaman room ditutup.
 */
object Room {
    private const val POLL_MS = 3000L
    private const val ONLINE_MS = 40_000L
    private const val DRIFT_MS = 3500L
    private const val WATCH_DRIFT_MS = 2000L // lagi nonton video: selisih lebih ketat biar adegan dan suara teman nyambung

    private val http by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build() }
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val sendLock = Mutex()
    private var app: Context? = null
    private var ctrl: PlayerController? = null
    private var loop: Job? = null

    /** Room yang lagi aktif (null = nggak lagi di room manapun) */
    var info by mutableStateOf<RoomInfo?>(null); private set
    var members by mutableStateOf<List<RoomMember>>(emptyList()); private set
    val saved = mutableStateListOf<SavedRoom>()
    var busy by mutableStateOf(false); private set
    var loadingSaved by mutableStateOf(false); private set
    /** Sandi room yang lagi dibuka (buat QR / bagikan). Cuma ada di memori + daftar "Room saya" milik akun sendiri. */
    var currentPw by mutableStateOf(""); private set

    val inRoom: Boolean get() = info != null
    val isHost: Boolean get() = info?.let { it.host == Account.uid } ?: false
    /** Boleh ganti lagu / jeda / geser? Host selalu boleh; anggota hanya kalau diizinkan host. */
    val canControl: Boolean get() = info?.let { it.host == Account.uid || it.allowControl } ?: true

    // status sinkron
    private var lastSeq = 0L
    private var lastQv = 0L
    private var forceApply = false
    private var suppressUntil = 0L
    private var clockOffset = 0.0
    private var clockSamples = 0

    fun attach(ctx: Context, c: PlayerController) { app = ctx.applicationContext; ctrl = c }

    private fun toast(m: String) { app?.let { Toast.makeText(it, m, Toast.LENGTH_SHORT).show() } }

    // ------------------------------------------------------------------ jam server (biar posisi antar HP nyambung)

    private fun serverNow(): Long = System.currentTimeMillis() + clockOffset.toLong()

    /** Header "Date" Firestore cuma presisi detik; dirata-rata dari banyak respons biar selisih jam HP ketemu (±0,5 dtk) */
    private fun calibrate(dateMs: Long, localMid: Long) {
        val sample = (dateMs + 500 - localMid).toDouble()
        clockSamples = (clockSamples + 1).coerceAtMost(30)
        clockOffset = if (clockSamples == 1) sample else clockOffset + (sample - clockOffset) / clockSamples
    }

    // ------------------------------------------------------------------ Firestore REST

    private class Resp(val code: Int, val body: String) { val ok get() = code in 200..299 }

    private suspend fun call(method: String, path: String, query: String = "", body: JSONObject? = null): Resp = withContext(Dispatchers.IO) {
        val t = auth.currentUser?.getIdToken(false)?.await()?.token ?: throw IOException("belum login")
        val url = "https://firestore.googleapis.com/v1/projects/${FirebaseApp.getInstance().options.projectId}/databases/(default)/documents/$path" +
            (if (query.isNotEmpty()) "?$query" else "")
        val rb = when {
            body != null -> body.toString().toRequestBody(jsonType)
            method == "GET" || method == "DELETE" -> null
            else -> "{}".toRequestBody(jsonType)
        }
        val req = Request.Builder().url(url).header("Authorization", "Bearer $t").method(method, rb).build()
        val t0 = System.currentTimeMillis()
        http.newCall(req).execute().use { r ->
            val date = r.headers.getDate("Date")?.time
            if (date != null) calibrate(date, (t0 + System.currentTimeMillis()) / 2)
            Resp(r.code, r.body?.string().orEmpty())
        }
    }

    private fun fv(v: Any): JSONObject = when (v) {
        is Boolean -> JSONObject().put("booleanValue", v)
        is Int -> JSONObject().put("integerValue", v.toString())
        is Long -> JSONObject().put("integerValue", v.toString())
        else -> JSONObject().put("stringValue", v.toString())
    }

    private fun fields(vararg kv: Pair<String, Any>): JSONObject {
        val f = JSONObject()
        kv.forEach { f.put(it.first, fv(it.second)) }
        return JSONObject().put("fields", f)
    }

    private fun mask(vararg keys: String) = keys.joinToString("&") { "updateMask.fieldPaths=$it" }

    private fun JSONObject.fStr(k: String) = optJSONObject(k)?.optString("stringValue", "") ?: ""
    private fun JSONObject.fLng(k: String) = optJSONObject(k)?.optString("integerValue", "0")?.toLongOrNull() ?: 0L
    private fun JSONObject.fBool(k: String) = optJSONObject(k)?.optBoolean("booleanValue", false) ?: false

    // ------------------------------------------------------------------ id & sandi

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun normName(n: String) = n.trim().lowercase().replace(Regex("\\s+"), " ")

    /** Nama room unik se-aplikasi: id dokumen dibuat dari nama-nya */
    fun idOf(name: String): String = "r" + MessageDigest.getInstance("SHA-256").digest(normName(name).toByteArray()).hex().take(24)

    private fun hashPass(pass: String, salt: ByteArray): String =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(PBEKeySpec(pass.toCharArray(), salt, 12000, 160)).encoded.hex()

    private fun unhex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun parseInfo(id: String, f: JSONObject) = RoomInfo(
        id = id, name = f.fStr("name"), host = f.fStr("host"), hostName = f.fStr("hostName"),
        allowControl = f.fBool("allow"), open = f.fBool("open"), created = f.fLng("created")
    )

    // ------------------------------------------------------------------ QR

    /** Isi QR: lexiaa-room://join?n=<nama>&p=<sandi> */
    fun qrPayload(name: String, pw: String): String =
        "lexiaa-room://join?n=" + android.net.Uri.encode(name) + "&p=" + android.net.Uri.encode(pw)

    /** Baca isi QR -> (nama, sandi), atau null kalau bukan QR room Lexiaa */
    fun parseQr(raw: String?): Pair<String, String>? {
        val u = runCatching { android.net.Uri.parse(raw ?: return null) }.getOrNull() ?: return null
        if (u.scheme != "lexiaa-room") return null
        val n = u.getQueryParameter("n") ?: return null
        val p = u.getQueryParameter("p") ?: return null
        return n to p
    }

    // ------------------------------------------------------------------ daftar "Room saya"

    fun refreshSaved() {
        val me = Account.uid ?: return
        if (loadingSaved) return
        scope.launch {
            loadingSaved = true
            try {
                val r = call("GET", "users/$me/rooms", "pageSize=100")
                if (!r.ok) return@launch
                val docs = JSONObject(r.body.ifBlank { "{}" }).optJSONArray("documents") ?: JSONArray()
                val out = ArrayList<SavedRoom>()
                for (i in 0 until docs.length()) {
                    val d = docs.getJSONObject(i)
                    val f = d.optJSONObject("fields") ?: continue
                    val id = d.getString("name").substringAfterLast('/')
                    val s = SavedRoom(id, f.fStr("name"), f.fStr("pw"), f.fLng("created"), f.fStr("hostName"), f.fBool("host"))
                    // cek room masih ada & belum dibuat ulang; kalau sudah hilang, buang dari daftar (harus masuk lagi pakai nama + sandi)
                    val rr = call("GET", "rooms/$id")
                    if (rr.code == 404) { call("DELETE", "users/$me/rooms/$id"); continue }
                    if (rr.ok) {
                        val rf = JSONObject(rr.body).optJSONObject("fields")
                        if (rf != null && rf.fLng("created") != s.created) { call("DELETE", "users/$me/rooms/$id"); continue }
                        out.add(s.copy(hostName = rf?.fStr("hostName") ?: s.hostName))
                    } else out.add(s)
                }
                saved.clear(); saved.addAll(out)
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
            } finally { loadingSaved = false }
        }
    }

    private suspend fun saveEntry(me: String, i: RoomInfo, pw: String) {
        call("PATCH", "users/$me/rooms/${i.id}", body = fields(
            "name" to i.name, "pw" to pw, "created" to i.created, "hostName" to i.hostName, "host" to (i.host == me)
        ))
    }

    // ------------------------------------------------------------------ buat / masuk / keluar / hapus

    /** onDone(null) = berhasil, selain itu pesan error buat ditampilkan */
    fun create(name: String, pass: String, onDone: (String?) -> Unit) {
        val me = Account.uid ?: return onDone(tx("Masuk dengan Google dulu"))
        val n = name.trim()
        if (n.length < 3) return onDone(tx("Nama room minimal 3 huruf"))
        if (n.length > 30) return onDone(tx("Nama room maksimal 30 huruf"))
        if (pass.length < 4) return onDone(tx("Sandi minimal 4 karakter"))
        if (busy) return
        scope.launch {
            busy = true
            try {
                val id = idOf(n)
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val now = System.currentTimeMillis()
                val body = fields(
                    "name" to n, "host" to me, "hostName" to (Account.name ?: "Host"),
                    "salt" to salt.hex(), "pw" to hashPass(pass, salt),
                    "allow" to false, "open" to true, "created" to now,
                    "qv" to 0L, "seq" to 0L, "idx" to 0L, "playing" to false, "pos" to 0L, "posAt" to 0L, "by" to "", "queue" to "[]"
                )
                val r = call("POST", "rooms", "documentId=$id", body)
                when {
                    r.code == 409 -> onDone(tx("Nama room itu sudah dipakai, coba nama lain"))
                    r.code == 403 -> onDone(tx("Ditolak server. Cek aturan Firestore (firestore.rules) sudah dipublish."))
                    !r.ok -> onDone(tx("Gagal bikin room") + " (${r.code})")
                    else -> {
                        val f = JSONObject(r.body).optJSONObject("fields") ?: body.getJSONObject("fields")
                        begin(me, parseInfo(id, f), pass)
                        onDone(null)
                    }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                onDone(tx("Gagal nyambung. Cek internet lu."))
            } finally { busy = false }
        }
    }

    fun join(name: String, pass: String, onDone: (String?) -> Unit) {
        val me = Account.uid ?: return onDone(tx("Masuk dengan Google dulu"))
        if (name.isBlank() || pass.isEmpty()) return onDone(tx("Isi nama room dan sandinya"))
        if (busy) return
        scope.launch {
            busy = true
            try {
                val id = idOf(name)
                val r = call("GET", "rooms/$id")
                val f = if (r.ok) JSONObject(r.body).optJSONObject("fields") else null
                val salt = f?.fStr("salt").orEmpty()
                val okPass = f != null && salt.isNotEmpty() && hashPass(pass, unhex(salt)) == f.fStr("pw")
                if (!okPass) { onDone(tx("Nama room atau sandi salah")); return@launch }
                val i = parseInfo(id, f!!)
                if (i.host != me && !i.open) {
                    // tetap disimpan ke "Room saya" biar bisa masuk lagi nanti pas host sudah masuk
                    saveEntry(me, i, pass); refreshSaved()
                    onDone(tx("Room-nya ketemu, tapi host belum masuk. Coba lagi nanti dari Room saya."))
                    return@launch
                }
                begin(me, i, pass)
                onDone(null)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                onDone(tx("Gagal nyambung. Cek internet lu."))
            } finally { busy = false }
        }
    }

    /** Masuk lagi ke room yang sudah ada di "Room saya" (tanpa ngetik sandi) */
    fun enter(s: SavedRoom, onDone: (String?) -> Unit) {
        val me = Account.uid ?: return onDone(tx("Masuk dengan Google dulu"))
        if (busy) return
        scope.launch {
            busy = true
            try {
                val r = call("GET", "rooms/${s.id}")
                if (r.code == 404) { call("DELETE", "users/$me/rooms/${s.id}"); saved.removeAll { it.id == s.id }; onDone(tx("Room ini sudah dihapus. Masuk lagi pakai nama dan sandi kalau dibuat ulang.")); return@launch }
                if (!r.ok) { onDone(tx("Gagal nyambung. Cek internet lu.")); return@launch }
                val f = JSONObject(r.body).optJSONObject("fields") ?: run { onDone(tx("Gagal nyambung. Cek internet lu.")); return@launch }
                if (f.fLng("created") != s.created) {
                    call("DELETE", "users/$me/rooms/${s.id}"); saved.removeAll { it.id == s.id }
                    onDone(tx("Room ini sudah dihapus. Masuk lagi pakai nama dan sandi kalau dibuat ulang.")); return@launch
                }
                val i = parseInfo(s.id, f)
                if (i.host != me && !i.open) { onDone(tx("Host belum masuk room. Coba lagi nanti.")); return@launch }
                begin(me, i, s.pw)
                onDone(null)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                onDone(tx("Gagal nyambung. Cek internet lu."))
            } finally { busy = false }
        }
    }

    private suspend fun begin(me: String, i: RoomInfo, pw: String) {
        // pindah dari room lain: keluar dulu
        info?.let { if (it.id != i.id) leaveNow(stopMusic = true) }
        var cur = i
        if (i.host == me) {
            call("PATCH", "rooms/${i.id}", mask("open", "hostName"), fields("open" to true, "hostName" to (Account.name ?: i.hostName)))
            cur = i.copy(open = true)
        }
        val g = call("GET", "rooms/${i.id}")
        val f = if (g.ok) JSONObject(g.body).optJSONObject("fields") else null
        lastSeq = f?.fLng("seq") ?: 0L
        lastQv = if (i.host != me) -1L else (f?.fLng("qv") ?: 0L) // anggota baru: paksa muat antrean room
        forceApply = i.host != me // anggota yang baru masuk langsung nyamain lagu yang lagi diputar
        currentPw = pw
        info = cur
        members = emptyList()
        beat(me, cur.id)
        saveEntry(me, cur, pw)
        loop?.cancel()
        loop = scope.launch { runLoop(cur.id) }
        refreshSaved()
    }

    /** Keluar dari room (tombol "Keluar room"). Lagu berhenti di HP ini; anggota lain tetap lanjut. Kalau host: semua ikut keluar, room tetap ada. */
    fun leave() {
        val i = info ?: return
        val me = Account.uid ?: return
        val host = i.host == me
        val seq = ++lastSeq
        leaveNow(stopMusic = true)
        scope.launch {
            try {
                if (host) call("PATCH", "rooms/${i.id}", mask("open", "playing", "seq", "by"), fields("open" to false, "playing" to false, "seq" to seq, "by" to me))
                call("DELETE", "rooms/${i.id}/members/$me")
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
    }

    /** Host menghapus room: semua anggota keluar dan harus masuk lagi pakai nama + sandi kalau room dibuat ulang */
    fun deleteRoom() {
        val i = info ?: return
        val me = Account.uid ?: return
        if (i.host != me) return
        leaveNow(stopMusic = true)
        scope.launch {
            try {
                val m = call("GET", "rooms/${i.id}/members", "pageSize=100")
                if (m.ok) {
                    val docs = JSONObject(m.body.ifBlank { "{}" }).optJSONArray("documents") ?: JSONArray()
                    for (k in 0 until docs.length()) call("DELETE", "rooms/${i.id}/members/" + docs.getJSONObject(k).getString("name").substringAfterLast('/'))
                }
                call("DELETE", "rooms/${i.id}")
                call("DELETE", "users/$me/rooms/${i.id}")
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            saved.removeAll { it.id == i.id }
        }
    }

    /** Hapus room dari daftar "Room saya" (bukan host). Harus masukin nama + sandi lagi kalau mau balik. */
    fun forget(s: SavedRoom) {
        val me = Account.uid ?: return
        saved.removeAll { it.id == s.id }
        scope.launch { runCatching { call("DELETE", "users/$me/rooms/${s.id}") } }
    }

    fun setAllowControl(on: Boolean) {
        val i = info ?: return
        if (!isHost) return
        info = i.copy(allowControl = on)
        scope.launch { runCatching { call("PATCH", "rooms/${i.id}", mask("allow"), fields("allow" to on)) } }
    }

    /** Dipanggil Account.signOut: sesi room ikut berakhir */
    fun onSignOut() {
        if (info != null) leaveNow(stopMusic = true)
        saved.clear()
    }

    private fun leaveNow(stopMusic: Boolean) {
        loop?.cancel(); loop = null
        info = null; members = emptyList()
        if (stopMusic) stopLocal()
    }

    private fun stopLocal() {
        suppress()
        ctrl?.player?.let { runCatching { it.pause(); it.clearMediaItems() } }
        ctrl?.restoreLocalPlayback()
    }

    private fun suppress() { suppressUntil = System.currentTimeMillis() + 2500 }
    private fun quiet() = System.currentTimeMillis() < suppressUntil

    // ------------------------------------------------------------------ loop sinkron (tiap ~3 dtk)

    private suspend fun beat(me: String, id: String) {
        call("PATCH", "rooms/$id/members/$me", body = fields(
            "name" to (Account.name ?: "Anggota"), "photo" to (Account.photo ?: ""), "at" to serverNow()
        ))
    }

    private suspend fun loadMembers(id: String) {
        val r = call("GET", "rooms/$id/members", "pageSize=100")
        if (!r.ok) return
        val docs = JSONObject(r.body.ifBlank { "{}" }).optJSONArray("documents") ?: return
        val now = serverNow()
        val host = info?.host
        val list = ArrayList<RoomMember>()
        for (k in 0 until docs.length()) {
            val d = docs.getJSONObject(k)
            val f = d.optJSONObject("fields") ?: continue
            val uid = d.getString("name").substringAfterLast('/')
            list.add(RoomMember(uid, f.fStr("name").ifBlank { "Anggota" }, f.fStr("photo").ifEmpty { null }, now - f.fLng("at") < ONLINE_MS))
        }
        members = list.sortedWith(compareByDescending<RoomMember> { it.uid == host }.thenByDescending { it.online }.thenBy { it.name.lowercase() })
    }

    private suspend fun runLoop(id: String) {
        var n = 0
        while (scope.isActive && info?.id == id) {
            try { tick(id, n++) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* offline sebentar: coba lagi */ }
            delay(POLL_MS)
        }
    }

    private suspend fun tick(id: String, n: Int) {
        val me = Account.uid ?: return
        val r = call("GET", "rooms/$id")
        if (info?.id != id) return
        if (r.code == 404) {
            call("DELETE", "users/$me/rooms/$id")
            saved.removeAll { it.id == id }
            leaveNow(stopMusic = true)
            toast(tx("Room dihapus oleh host"))
            return
        }
        if (!r.ok) return
        val f = JSONObject(r.body).optJSONObject("fields") ?: return
        val ni = parseInfo(id, f)
        info = ni
        if (ni.host != me && !ni.open) {
            leaveNow(stopMusic = true)
            runCatching { call("DELETE", "rooms/$id/members/$me") }
            toast(tx("Host keluar dari room"))
            return
        }
        applyRemote(f, me)
        if (n % 4 == 0) { beat(me, id); loadMembers(id) } else if (n == 1) loadMembers(id)
    }

    private fun applyRemote(f: JSONObject, me: String) {
        val c = ctrl ?: return
        val p = c.player ?: return
        val seq = f.fLng("seq"); val qv = f.fLng("qv"); val by = f.fStr("by")
        val playing = f.fBool("playing")
        val idx = f.fLng("idx").toInt()
        val pos = f.fLng("pos"); val posAt = f.fLng("posAt")
        val rSpd = f.fStr("spd").toFloatOrNull()?.coerceIn(0.25f, 3f) ?: 1f // kecepatan room (room lama tanpa field ini = 1x)
        val rRep = f.fBool("rep")
        val expected = (if (playing) pos + ((serverNow() - posAt) * rSpd).toLong() else pos).coerceAtLeast(0L)

        if (seq != lastSeq || forceApply) {
            val changedByOther = by != me || forceApply
            lastSeq = seq
            val first = forceApply
            forceApply = false
            if (!changedByOther) { lastQv = qv; return }
            suppress()
            if (qv != lastQv || (first && p.mediaItemCount == 0)) {
                lastQv = qv
                val songs = parseQueue(f.fStr("queue"))
                if (songs.isNotEmpty()) c.applyRoom(songs, idx, expected, playing)
            } else if (idx != p.currentMediaItemIndex && idx in 0 until p.mediaItemCount) {
                p.seekTo(idx, expected); p.playWhenReady = playing
            } else if (p.mediaItemCount > 0) {
                if (kotlin.math.abs(p.currentPosition - expected) > 800) p.seekTo(expected)
                if (p.playbackState == androidx.media3.common.Player.STATE_IDLE) p.prepare()
                p.playWhenReady = playing
            }
            c.applyRoomMode(rSpd, rRep)
        } else if (playing && p.isPlaying && kotlin.math.abs(p.currentPosition - expected) > (if (c.current?.video == true) WATCH_DRIFT_MS else DRIFT_MS)) {
            suppress(); p.seekTo(expected) // geser kejauhan (internet lambat / buffering): samakan lagi
        }
    }

    private fun parseQueue(s: String): List<Song> = runCatching {
        val a = JSONArray(s)
        (0 until a.length()).map { k ->
            val o = a.getJSONObject(k)
            Song(title = o.optString("t"), artist = o.optString("a"), id = o.optString("i"),
                artUrl = o.optString("u").ifEmpty { null }, durationSec = o.optInt("d"), video = o.optBoolean("v"))
        }.filter { it.id.isNotEmpty() }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------------ kirim status (host / anggota yang diizinkan)

    /** PlayerController memanggil ini sebelum aksi yang mengubah lagu. false = ditolak (host belum mengizinkan anggota). */
    fun allowChange(): Boolean {
        if (info == null || canControl) return true
        toast(tx("Host belum mengizinkan anggota mengubah lagu"))
        return false
    }

    /** Aksi lokal (putar lagu, jeda, geser, antrean) selesai: kabarkan ke room */
    fun onLocalChange(withQueue: Boolean, withMode: Boolean = false) {
        if (info == null || quiet() || !canControl) return
        scope.launch { delay(250); publish(withQueue, withMode) }
    }

    /** Lagu berganti sendiri (habis -> lagu berikutnya): hanya host yang mengabarkan, biar nggak dobel */
    fun onTransition() {
        if (info == null || quiet() || !isHost) return
        scope.launch { delay(250); publish(false) }
    }

    private suspend fun publish(withQueue: Boolean, withMode: Boolean = false) {
        val i = info ?: return
        val me = Account.uid ?: return
        val p = ctrl?.player ?: return
        if (!canControl) return
        val playing = p.playWhenReady && p.playbackState != androidx.media3.common.Player.STATE_ENDED
        val idx = p.currentMediaItemIndex
        val pos = p.currentPosition
        val at = serverNow()
        val seq = ++lastSeq
        val keys = arrayListOf("playing", "idx", "pos", "posAt", "seq", "by")
        val kv = arrayListOf<Pair<String, Any>>("playing" to playing, "idx" to idx.toLong(), "pos" to pos, "posAt" to at, "seq" to seq, "by" to me)
        // kecepatan & ulangi: host selalu menyertakan; anggota yang diizinkan cuma kalau memang dia yang mengubahnya
        if (withMode || isHost) {
            keys += "spd"; keys += "rep"
            kv += "spd" to p.playbackParameters.speed.toString()
            kv += "rep" to (p.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE)
        }
        if (withQueue) {
            val a = JSONArray()
            for (k in 0 until minOf(p.mediaItemCount, 200)) {
                val s = p.getMediaItemAt(k).toSong()
                a.put(JSONObject().put("t", s.title).put("a", s.artist).put("i", s.id).put("u", s.artUrl ?: "").put("d", s.durationSec).put("v", s.video))
            }
            lastQv += 1
            keys += "queue"; keys += "qv"
            kv += "queue" to a.toString(); kv += "qv" to lastQv
        }
        sendLock.withLock {
            try { call("PATCH", "rooms/${i.id}", mask(*keys.toTypedArray()), fields(*kv.toTypedArray())) }
            catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
    }
}
