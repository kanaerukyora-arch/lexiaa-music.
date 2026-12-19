package com.lexiaa.music

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Satu nomor virtual dari API Dinonic. */
data class VNumber(val id: String, val country: String, val number: String) {
    /** Nomor dengan awalan "+" (format yang diminta otp-checker). */
    val display: String get() = if (number.startsWith("+")) number else "+$number"
    val countryLabel: String get() = country.replaceFirstChar { it.uppercase() }
}

class VNumberPage(val page: Int, val totalPages: Int, val total: Int, val numbers: List<VNumber>)

/** Satu OTP masuk. Format isinya belum diketahui pasti, jadi semua field disimpan apa adanya. */
class VOtp(val fields: List<Pair<String, String>>, val raw: String) {
    /** Kode OTP kalau ada field bernama otp/code/kode/pin; selain itu null. */
    val code: String? get() = fields.firstOrNull { it.first.lowercase() in CODE_KEYS }?.second?.takeIf { it.isNotBlank() }
    private companion object { val CODE_KEYS = setOf("otp", "code", "kode", "pin") }
}

class VOtpResult(val message: String, val otps: List<VOtp>)

/**
 * Nomor virtual + cek OTP lewat API Dinonic (kunci yang sama dengan BeautyPlus: BuildConfig.DINONIC_API_KEY).
 *  - GET /tools/virtual-numbers?apikey=&page=       (50 nomor per halaman)
 *  - GET /tools/otp-checker?apikey=&number=%2B...   (nomor dengan awalan +)
 * Nomor virtual ini nomor bersama: OTP-nya bisa dibaca siapa saja yang memakai nomor yang sama.
 */
object VirtualNumberApi {
    private const val BASE = "https://api.dinonic.web.id/tools"
    private const val PREFS = "virtual_numbers"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun requireKey(): String {
        val key = BuildConfig.DINONIC_API_KEY.trim()
        if (key.isBlank()) {
            throw IOException("API key Dinonic nggak ikut ke APK ini. Pastikan GitHub Secret DINONIC_API_KEY ada, jalankan ulang workflow Build APK, lalu pasang APK dari run terbaru.")
        }
        return key
    }

    private suspend fun getJson(url: okhttp3.HttpUrl): JSONObject {
        val req = Request.Builder().url(url).get().header("Accept", "application/json").build()
        return client.newCall(req).await().use { response ->
            val body = response.body?.string().orEmpty()
            HdLog.note("Nomor virtual: HTTP ${response.code} ${url.encodedPath} len=${body.length}")
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (!response.isSuccessful) {
                val msg = json?.optString("message").orEmpty().ifBlank { body.take(240) }
                throw IOException("Server nomor virtual gagal: HTTP ${response.code} $msg")
            }
            if (json == null) throw IOException("Balasan server bukan JSON: ${body.take(240)}")
            if (!json.optBoolean("status", false)) {
                throw IOException(json.optString("message").ifBlank { "Server menolak permintaan: ${body.take(240)}" })
            }
            json
        }
    }

    suspend fun list(page: Int): VNumberPage = withContext(Dispatchers.IO) {
        val url = "$BASE/virtual-numbers".toHttpUrl().newBuilder()
            .addQueryParameter("apikey", requireKey())
            .addQueryParameter("page", page.toString())
            .build()
        val result = getJson(url).optJSONObject("result") ?: throw IOException("Balasan tidak memuat daftar nomor.")
        val arr = result.optJSONArray("numbers") ?: JSONArray()
        val numbers = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val number = o.optString("number").trim()
            if (number.isEmpty()) null else VNumber(o.optString("id").ifBlank { number }, o.optString("country"), number)
        }
        VNumberPage(
            page = result.optInt("page", page),
            totalPages = result.optInt("totalPages", 1).coerceAtLeast(1),
            total = result.optInt("total", numbers.size),
            numbers = numbers
        )
    }

    suspend fun checkOtp(number: VNumber): VOtpResult = withContext(Dispatchers.IO) {
        val url = "$BASE/otp-checker".toHttpUrl().newBuilder()
            .addQueryParameter("apikey", requireKey())
            .addQueryParameter("number", number.display)   // "+" otomatis jadi %2B
            .build()
        val json = getJson(url)
        val arr = json.optJSONObject("result")?.optJSONArray("otps") ?: JSONArray()
        val otps = (0 until arr.length()).map { i -> parseOtp(arr.opt(i)) }
        VOtpResult(json.optString("message"), otps)
    }

    private fun parseOtp(v: Any?): VOtp = when (v) {
        is JSONObject -> {
            val fields = mutableListOf<Pair<String, String>>()
            val keys = v.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val value = v.opt(k)
                if (value != null && value != JSONObject.NULL) fields += k to value.toString()
            }
            VOtp(fields, v.toString())
        }
        else -> VOtp(listOf("pesan" to v.toString()), v.toString())
    }

    // ------------------------------------------------------------- nomor terpilih (disimpan lokal)

    fun saveSelected(ctx: Context, n: VNumber?) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (n == null) { remove("id"); remove("country"); remove("number") }
            else { putString("id", n.id); putString("country", n.country); putString("number", n.number) }
        }.apply()
    }

    fun loadSelected(ctx: Context): VNumber? {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val number = sp.getString("number", null)?.takeIf { it.isNotBlank() } ?: return null
        return VNumber(sp.getString("id", null) ?: number, sp.getString("country", null).orEmpty(), number)
    }
}
