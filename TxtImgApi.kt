package com.lexiaa.music

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

// =====================================================================================
//  TEKS KE GAMBAR - lapisan data
//  Port dari script Node.js "txtoimg" (Khafa) ke Kotlin. Layanan pihak ketiga app-v1.live3d.io.
//  Request ditandatangani seperti klien resminya: RSA (kunci publik) + AES-CBC -> header fp, fp1, x-guide, x-sign, x-code.
//  Alur: POST /create -> dapat task_id -> POST /check-status tiap 5 detik sampai status 2 (selesai) atau 3 (gagal).
//  Layanan ini bisa mengubah aturan tanda tangannya kapan saja; kalau semua request mendadak ditolak, tekan "Salin log".
//  Filter keamanan server dihormati apa adanya: kalau diblokir, pesannya ditampilkan, nggak ada usaha menembusnya.
// =====================================================================================

class TxtImgException(msg: String) : IOException(msg)

data class TxtImgResult(val taskId: String, val imageUrl: String, val prompt: String)

object TxtImg {
    private const val HOST = "https://app-v1.live3d.io/aitools/of"
    private const val APP_ID = "aifaceswap"
    private const val U_ID = "1H5tRtzsBkqXcaJ"
    private const val FN_NAME = "demo-ai-body-v1"
    private const val BRAND_KEY = "8f3f0c7387123ae0"
    private const val THEME = "83EmcUoQTUv50LhNx0VrdcK8rcGexcP35FcZDcpgWsAXEyO4xqL5shCY6sFIWB2Q"
    private const val MODEL = "AbsoluteReality_v1.8.1.safetensors"
    private const val CFG = 7
    private const val MAX_ATTEMPTS = 30
    private const val POLL_MS = 5000L
    const val UA = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Mobile Safari/537.36"
    const val IMAGE_BASE = "https://temp.live3d.io/"
    const val DEFAULT_NEGATIVE = "lowres, bad anatomy, bad hands, extra fingers, missing fingers, text, watermark, signature, worst quality, low quality, jpeg artifacts, blurry"

    private val PUBLIC_KEY_B64 = listOf(
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQCwlO+boC6cwRo3UfXVBadaYwcX",
        "0zKS2fuVNY2qZ0dgwb1NJ+/Q9FeAosL4ONiosD71on3PVYqRUlL5045mvH2K9i8b",
        "AFVMEip7E6RMK6tKAAif7xzZrXnP1GZ5Rijtqdgwh+YmzTo39cuBCsZqK9oEoeQ3",
        "r/myG9S+9cR5huTuFQIDAQAB"
    ).joinToString("")

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).followRedirects(true).build()

    private val rnd = SecureRandom()

    /** Satu fingerprint per sesi aplikasi (create dan check-status harus memakai fp yang sama). */
    private val fingerprint: String by lazy { ByteArray(16).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) } }

    private val logs = java.util.ArrayDeque<String>()
    @Synchronized fun note(s: String) { logs.addLast(s.take(2500)); while (logs.size > 50) logs.removeFirst() }
    @Synchronized fun dump(): String = logs.joinToString("\n")

    // ------------------------------------------------------------------------- kripto (padanan CryptoJS / crypto Node)

    private fun randomString(len: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        return buildString { repeat(len) { append(chars[rnd.nextInt(chars.length)]) } }
    }

    /** AES-128-CBC, kunci = IV = string 16 karakter, padding PKCS7, hasil base64 (sama dengan CryptoJS .toString()). */
    private fun aesEnc(data: String, key: String): String {
        val k = key.toByteArray(Charsets.UTF_8)
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(k))
        return Base64.encodeToString(c.doFinal(data.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    /** RSA PKCS#1 v1.5 dengan kunci publik situs, hasil base64. */
    private fun rsaEnc(data: String): String {
        val pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.decode(PUBLIC_KEY_B64, Base64.DEFAULT)))
        val c = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        c.init(Cipher.ENCRYPT_MODE, pub)
        return Base64.encodeToString(c.doFinal(data.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun cryptoHeaders(type: String): Map<String, String> {
        val now = System.currentTimeMillis()
        val n = now / 1000
        val r = UUID.randomUUID().toString()
        val i = randomString(16)
        val s = rsaEnc(i)
        val signStr = if (type == "upload") "$APP_ID:$r:$s" else "$APP_ID:$U_ID:$n:$r:$s"
        return mapOf(
            "fp" to fingerprint,
            "fp1" to aesEnc("$APP_ID:$fingerprint", i),
            "x-guide" to s,
            "x-sign" to aesEnc(signStr, i),
            "x-code" to now.toString()
        )
    }

    // ------------------------------------------------------------------------- jaringan

    private fun post(path: String, body: JSONObject, type: String): JSONObject {
        val b = Request.Builder().url("$HOST/$path")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("Accept", "application/json")
            .header("User-Agent", UA)
            .header("theme-version", THEME)
        cryptoHeaders(type).forEach { (k, v) -> b.header(k, v) }
        val text = try {
            client.newCall(b.build()).execute().use { r ->
                val t = r.body?.string().orEmpty()
                note("POST $path -> ${r.code}, ${t.length} B: ${t.replace(Regex("\\s+"), " ").take(600)}")
                if (!r.isSuccessful) throw TxtImgException("Server membalas HTTP ${r.code}")
                t
            }
        } catch (e: TxtImgException) { throw e
        } catch (e: java.net.SocketTimeoutException) { throw TxtImgException("Request timeout, coba lagi")
        } catch (e: IOException) { note("jaringan gagal: ${e.message}"); throw TxtImgException("Gagal terhubung: ${e.message ?: "cek koneksi internet"}") }
        return runCatching { JSONObject(text) }.getOrNull() ?: throw TxtImgException("Respons bukan JSON. Tekan Salin log untuk melihat isinya")
    }

    // ------------------------------------------------------------------------- alur utama

    suspend fun generate(prompt: String, negative: String, onStatus: (String) -> Unit): TxtImgResult = withContext(Dispatchers.IO) {
        val p = prompt.trim()
        if (p.isEmpty()) throw TxtImgException("Prompt tidak boleh kosong")
        if (p.length > 1000) throw TxtImgException("Prompt maksimal 1000 karakter")
        val neg = negative.trim().ifEmpty { DEFAULT_NEGATIVE }

        onStatus("Membuat tugas…")
        val createBody = JSONObject()
            .put("fn_name", FN_NAME).put("call_type", 3).put("data", "")
            .put("input", JSONObject()
                .put("cfg", CFG).put("lora", JSONArray()).put("model", MODEL)
                .put("negative_prompt", neg).put("prompt", p).put("request_from", 9))
            .put("origin_from", BRAND_KEY).put("request_from", 9)
        val created = post("create", createBody, "create")
        if (created.optInt("code") != 200) {
            throw TxtImgException(created.optString("message").ifBlank { "Gagal membuat tugas (code ${created.optInt("code")})" })
        }
        val taskId = created.optJSONObject("data")?.optString("task_id").orEmpty()
        if (taskId.isBlank()) throw TxtImgException("Server nggak mengembalikan task_id. Tekan Salin log lalu kirim isinya")

        val checkBody = JSONObject()
            .put("task_id", taskId).put("fn_name", FN_NAME).put("call_type", 3)
            .put("request_from", 9).put("origin_from", BRAND_KEY)

        for (attempt in 1..MAX_ATTEMPTS) {
            delay(POLL_MS)
            onStatus("Menunggu hasil… ($attempt/$MAX_ATTEMPTS)")
            val res = post("check-status", checkBody, "check")
            val data = res.optJSONObject("data")
            if (data == null) {
                val why = res.optString("message")
                if (res.optInt("code") != 200 && why.isNotBlank()) throw TxtImgException(why)
                continue
            }
            when (data.optInt("status", -1)) {
                2 -> {
                    val img = data.optString("result_image")
                    if (img.isBlank()) throw TxtImgException("Tugas selesai tapi gambarnya kosong. Tekan Salin log lalu kirim isinya")
                    val url = if (img.startsWith("http")) img else IMAGE_BASE + img.trimStart('/')
                    return@withContext TxtImgResult(taskId, url, p)
                }
                3 -> throw TxtImgException("Tugas gagal atau diblokir filter keamanan server. Coba prompt yang berbeda")
            }
        }
        throw TxtImgException("Waktu tunggu habis (sekitar 2,5 menit). Coba lagi")
    }
}
