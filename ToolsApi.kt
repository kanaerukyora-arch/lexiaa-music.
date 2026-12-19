package com.lexiaa.music

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** API helpers for the optional Lexiaa tools screen. */
object LexiaaToolsApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    data class ToolResult(val title: String, val detail: String, val raw: String)

    private fun execute(request: Request): String {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val reason = body.take(700).ifBlank { response.message }
                throw IOException("HTTP ${response.code}: $reason")
            }
            if (body.isBlank()) throw IOException("Server mengirim respons kosong")
            return body
        }
    }

    private fun validHttpUrl(value: String): String {
        val parsed = value.trim().toHttpUrlOrNullCompat()
            ?: throw IOException("Masukkan URL http/https yang valid")
        if (parsed.scheme != "https" && parsed.scheme != "http") throw IOException("URL harus http/https")
        return parsed.toString()
    }

    private fun String.toHttpUrlOrNullCompat() = try { toHttpUrl() } catch (_: Exception) { null }

    fun fazzcodeBypass(inputUrl: String): ToolResult {
        val key = BuildConfig.FAZZCODE_API_KEY.trim()
        if (key.isBlank()) throw IOException("FAZZCODE_API_KEY belum dipasang di GitHub Secrets")
        val url = validHttpUrl(inputUrl)
        val endpoint = "https://v1.fazzcode.eu.cc/api/bypass".toHttpUrl().newBuilder()
            .addQueryParameter("url", url).build()
        val request = Request.Builder().url(endpoint)
            .header("Authorization", "Bearer $key")
            .get().build()
        val raw = execute(request)
        val obj = JSONObject(raw)
        val result = obj.optJSONObject("result")
        val original = result?.optString("originalUrl").orEmpty()
        val target = result?.optString("bypassedUrl").orEmpty()
        val valid = result?.optBoolean("isValidUrl", false) == true
        val detail = if (target.isNotBlank()) "Tujuan: $target\nValid: $valid" else obj.optString("message", "Respons diterima, format hasil belum dikenali")
        return ToolResult("Fazzcode Bypass", "Asal: ${original.ifBlank { url }}\n$detail", raw)
    }

    fun fazzcodeRipBypass(input: String): ToolResult {
        val key = BuildConfig.FAZZCODE_API_KEY.trim()
        if (key.isBlank()) throw IOException("FAZZCODE_API_KEY belum dipasang di GitHub Secrets")
        val url = validHttpUrl(input)
        val body = JSONObject().put("param", url).toString().toRequestBody(jsonType)
        val request = Request.Builder().url("https://v1.fazzcode.eu.cc/api/rip-bypass")
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
            .post(body).build()
        val raw = execute(request)
        val obj = JSONObject(raw)
        val batch = obj.optJSONObject("batch")
        val detail = if (batch != null) {
            "Status: ${obj.optString("status")}\nTotal: ${batch.optInt("batch_total")} · Berhasil: ${batch.optInt("batch_success")} · Gagal: ${batch.optInt("batch_failed")}"
        } else "Respons diterima, tetapi struktur batch tidak ditemukan."
        return ToolResult("Fazzcode RIP Bypass", detail, raw)
    }

    fun sylvaticaLinkvertise(inputUrl: String): ToolResult {
        val key = BuildConfig.SYLVATICA_API_KEY.trim()
        if (key.isBlank()) throw IOException("SYLVATICA_API_KEY belum dipasang di GitHub Secrets")
        val url = validHttpUrl(inputUrl)
        val endpoint = "https://sylvatica.cloud/api/bypass/linkvertise".toHttpUrl().newBuilder()
            .addQueryParameter("url", url).addQueryParameter("apikey", key).build()
        val raw = execute(Request.Builder().url(endpoint).get().build())
        val obj = JSONObject(raw)
        val result = obj.optJSONObject("result")
        val target = result?.optString("bypassed_url").orEmpty()
        val success = result?.optBoolean("success", false) == true && obj.optBoolean("status", false)
        val detail = if (target.isNotBlank()) "Tujuan: $target\nBerhasil: $success" else "Respons diterima, tetapi URL tujuan tidak ditemukan."
        return ToolResult("Sylvatica Linkvertise", detail, raw)
    }

    /** Stable per-install ID; it is not a rotating/spoofed device identity. */
    fun installationFingerprint(context: Context): String {
        val prefs = context.getSharedPreferences("lexiaa_tools", Context.MODE_PRIVATE)
        val existing = prefs.getString("keyyss_install_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = "DEV_${UUID.randomUUID().toString().replace("-", "").take(8)}"
        prefs.edit().putString("keyyss_install_id", created).apply()
        return created
    }

    fun keyyssReaction(channelUrl: String, emojis: String, turnstileToken: String, fingerprint: String): ToolResult {
        val url = validHttpUrl(channelUrl)
        if (emojis.isBlank()) throw IOException("Masukkan minimal satu emoji")
        if (turnstileToken.isBlank()) throw IOException("Token Turnstile valid diperlukan dari proses verifikasi resmi Keyyss")
        val normalized = normalizeEmojiField(emojis)
        val payload = JSONObject()
            .put("url", url)
            .put("deviceFingerprint", fingerprint)
            .put("emojis", normalized)
            .put("turnstileToken", turnstileToken.trim())
        val request = Request.Builder().url("https://keyyss-react.web.id/api/react")
            .header("Content-Type", "application/json")
            .header("X-Device-Fingerprint", fingerprint)
            .post(payload.toString().toRequestBody(jsonType)).build()
        val raw = execute(request)
        val obj = JSONObject(raw)
        val cooldown = obj.optLong("cooldownRemainingSeconds", 0L)
        val limit = if (obj.has("newLimit")) obj.optString("newLimit") else "tidak disediakan"
        val detail = buildString {
            append("Status: ${if (obj.optBoolean("status", true)) "Respons diterima" else "Gagal"}")
            append("\nSisa limit: $limit")
            if (cooldown > 0) append("\nCooldown: ${cooldown}s")
        }
        return ToolResult("Keyyss WhatsApp Reaction", detail, raw)
    }

    // Match the original script's comma-slot normalization without generating a fake verification token.
    private fun normalizeEmojiField(raw: String): String {
        val parts = raw.split(',')
        var normalized = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
        while (normalized.split(',').size < parts.size) normalized += ","
        return normalized
    }
}
