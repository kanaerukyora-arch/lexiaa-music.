package com.lexiaa.music

import kotlin.math.abs

// =====================================================================================
//  DESU CRYPT - pembuka respons terenkripsi API doujindesu (doujin.desu.xxx/api/*).
//  Respons asli: {"_enc_resp_":"<hex>"}; hex -> XOR dengan kunci 32 karakter yang berganti tiap 1 jam (dihitung dari jam),
//  hasilnya teks URL-encoded berisi JSON. Dipakai oleh Doujin.native(). Tanpa dependency baru (cuma stdlib Kotlin).
//  SECRET = header X-App-Secret yang tertanam statis di bundle situsnya (bukan key milik lu). Kalau situs merotasinya,
//  cukup ganti konstanta ini.
// =====================================================================================
object DesuCrypt {
    const val SECRET = "dfdf72051dbfdc7d76889ebd31324e74"
    private const val SALT = "doujindesu-scrapers-cannot-read-this-super-secret-salt-2026-v2"
    private const val BUCKET = 3_600_000L

    /** selisih jam server - jam HP (ms), dari header Date respons. Bikin dekripsi tetap jalan walau jam HP meleset. */
    @Volatile private var skew = 0L

    fun sync(dateHeader: String?) {
        if (dateHeader.isNullOrBlank()) return
        runCatching {
            val server = java.time.ZonedDateTime.parse(dateHeader.trim(), java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            skew = server - System.currentTimeMillis()
        }
    }

    private fun keyFor(bucket: Long): String {
        val a = "${SALT}_$bucket"
        var r = 0
        for (ch in a) r = (r shl 5) - r + ch.code // Int meluap 32-bit, sama seperti JS
        var s = if (r == 0) 123456789L else abs(r.toLong())
        val sb = StringBuilder(32)
        repeat(32) {
            s = (s * 1664525L + 1013904223L) % 4294967296L
            sb.append((33 + (s % 93)).toInt().toChar())
        }
        return sb.toString()
    }

    private fun keys(): List<String> {
        val now = System.currentTimeMillis()
        val b = (now + skew) / BUCKET
        // jam server dulu, lalu jam HP apa adanya (kalau header Date nggak ada), masing-masing +-1 jam
        val buckets = listOf(b, b - 1, b + 1, now / BUCKET, now / BUCKET - 1, now / BUCKET + 1).distinct()
        return buckets.map { keyFor(it) }
    }

    private fun xor(hex: String, key: String): String {
        val n = hex.length / 2
        val out = StringBuilder(n)
        var o = 42
        for (l in 0 until n) {
            val u = hex.substring(l * 2, l * 2 + 2).toInt(16)
            val h = key[l % key.length].code
            out.append(((u xor h xor (l * 13) xor o) and 0xFF).toChar())
            o = (o + u) % 256
        }
        return out.toString()
    }

    /** Kunci salah bisa menghasilkan sampah tanpa error, jadi hasil dianggap benar hanya kalau berbentuk JSON. */
    private fun decryptHex(hex: String): String {
        val clean = hex.trim()
        if (clean.length < 2 || clean.length % 2 != 0 || !clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) throw IllegalStateException("Desu: payload bukan hex")
        for (k in keys()) {
            val txt = try { java.net.URLDecoder.decode(xor(clean, k).replace("+", "%2B"), "UTF-8").trim() } catch (e: Exception) { continue }
            if (txt.startsWith("{") || txt.startsWith("[")) return txt
        }
        throw IllegalStateException("Desu: gagal dekripsi (jam HP meleset atau salt berubah)")
    }

    /** Respons biasa dikembalikan apa adanya; yang berbentuk {"_enc_resp_":"..."} dibuka. */
    fun maybeDecrypt(body: String): String {
        val t = body.trim()
        if (!t.startsWith("{") || !t.contains("\"_enc_resp_\"")) return body
        val m = Regex("\"_enc_resp_\"\\s*:\\s*\"([^\"]*)\"").find(t) ?: return body
        return decryptHex(m.groupValues[1])
    }
}
