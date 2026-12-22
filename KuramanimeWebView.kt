package com.lexiaa.music

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume

// =====================================================================================
//  KURAMANIME WEBVIEW - WebView tersembunyi (nggak pernah ditampilkan ke user).
//  Kenapa WebView: atribut data-hls-src di #player baru dipasang oleh JavaScript situs (jLoadSecure) setelah
//  halaman jalan, jadi nggak ada di HTML hasil OkHttp/curl. WebView menjalankan JS-nya, kita tinggal baca DOM-nya.
//  Cara pasang:  Application/Activity.onCreate -> KuramanimeWebView.init(this)
//                Activity.onDestroy             -> KuramanimeWebView.release()
//  Satu WebView dipakai bergantian (Mutex): request kedua nunggu yang pertama selesai.
// =====================================================================================
object KuramanimeWebView {
    private const val TAG = "KuramaWebView"
    private const val BRIDGE = "KuramaBridge"

    /** Batas tunggu data-hls-src. */
    const val TIMEOUT_MS = 15_000L
    /** Tambahan waktu (sekali) kalau pas habis ternyata masih di halaman tantangan Cloudflare. */
    private const val CF_EXTRA_MS = 15_000L
    private const val POLL_MS = 500L
    /** Batas tunggu fetchHtml() (cadangan scraper kalau OkHttp ditolak Cloudflare). */
    private const val HTML_TIMEOUT_MS = 25_000L

    @Volatile private var appCtx: Context? = null
    @Volatile private var webView: WebView? = null // hanya disentuh dari main thread
    private val mutex = Mutex()
    private val main = Handler(Looper.getMainLooper())

    // status sesi yang sedang jalan (direset tiap navigate)
    @Volatile private var hlsFromJs: String? = null   // dikirim hook JS lewat KuramaBridge
    @Volatile private var sniffedM3u8: String? = null // m3u8 pertama yang lewat di jaringan (cadangan)

    /** JS yang dibaca tiap polling: judul halaman (deteksi Cloudflare), readyState, URL aktif, dan nilai data-hls-src kalau ada. */
    private const val PROBE_JS = "(function(){" +
        "var e=document.querySelector('[data-hls-src]');" +
        "var h=e?(e.getAttribute('data-hls-src')||''):'';" +
        "if(!h){var s=document.querySelector('video source[src*=\".m3u8\"],video[src*=\".m3u8\"]');if(s)h=s.getAttribute('src')||'';}" +
        "return JSON.stringify({t:document.title||'',r:document.readyState,l:location.href,h:h});" +
        "})()"

    /** Dipasang tiap halaman selesai dimuat: MutationObserver yang langsung kabari Kotlin begitu data-hls-src muncul. */
    private const val HOOK_JS = "(function(){try{" +
        "if(window.__kuramaHook)return;window.__kuramaHook=1;" +
        "function chk(){var e=document.querySelector('[data-hls-src]');var s=e&&e.getAttribute('data-hls-src');" +
        "if(s){$BRIDGE.onHls(s);return true;}return false;}" +
        "if(chk())return;" +
        "new MutationObserver(function(){chk();}).observe(document.documentElement," +
        "{subtree:true,childList:true,attributes:true,attributeFilter:['data-hls-src']});" +
        "}catch(err){$BRIDGE.onLog('hook error: '+err);}})()"

    // ---------------------------------------------------------------- JS -> Kotlin

    private class Bridge {
        /** Dipanggil hook JS saat data-hls-src terbaca. (Jalan di thread JavaBridge, bukan main thread.) */
        @JavascriptInterface
        fun onHls(src: String?) {
            if (!src.isNullOrBlank() && hlsFromJs == null) {
                hlsFromJs = src.trim()
                Log.d(TAG, "bridge: data-hls-src diterima")
            }
        }

        @JavascriptInterface
        fun onLog(msg: String?) {
            Log.d(TAG, "js: $msg")
        }
    }

    private val client = object : WebViewClient() {
        /** Tahan navigasi ke skema non-http (intent://, market://, dll) yang biasanya dari iklan/popup. */
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val u = request?.url?.toString().orEmpty()
            return !(u.startsWith("http://") || u.startsWith("https://"))
        }

        /** Intip lalu lintas jaringan: m3u8 pertama disimpan sebagai cadangan kalau data-hls-src nggak ketemu. */
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val u = request?.url
            if (u != null && sniffedM3u8 == null && u.path.orEmpty().contains(".m3u8", ignoreCase = true)) {
                sniffedM3u8 = u.toString()
                Log.d(TAG, "sniff: m3u8 lewat di jaringan")
            }
            return null // biarkan WebView lanjut seperti biasa
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            if (url != null && url.startsWith("http")) view?.evaluateJavascript(HOOK_JS, null)
        }
    }

    // ---------------------------------------------------------------- siklus hidup

    /**
     * Siapkan WebView. Panggil sekali dari Application/Activity (main thread). Kalau terlanjur dipanggil dari thread lain,
     * WebView dibuat nanti secara lazy di main thread saat pertama dipakai.
     */
    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) ensureView()
    }

    /** Hancurkan WebView (panggil di onDestroy). Aman dipanggil dari thread mana pun; init() lagi kalau mau dipakai ulang. */
    fun release() {
        val job = Runnable {
            webView?.let { v ->
                runCatching { v.stopLoading() }
                runCatching { v.removeJavascriptInterface(BRIDGE) }
                runCatching { v.destroy() }
            }
            webView = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) job.run() else main.post(job)
    }

    /** Bikin WebView kalau belum ada. HARUS di main thread. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureView(): WebView? {
        webView?.let { return it }
        val c = appCtx ?: return null
        val v = WebView(c)
        val s = v.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.userAgentString = KuramaConfig.UA
        s.blockNetworkImage = true                    // hemat bandwidth, gambar nggak dibutuhkan
        s.loadsImagesAutomatically = false
        s.mediaPlaybackRequiresUserGesture = true     // video jangan autoplay (hemat kuota)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)            // tolak popup iklan
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true) // Cloudflare butuh cookie clearance
        v.addJavascriptInterface(Bridge(), BRIDGE)
        v.webViewClient = client
        webView = v
        return v
    }

    // ---------------------------------------------------------------- API publik

    /**
     * Buka halaman episode di WebView tersembunyi, tunggu JS situs memasang data-hls-src, lalu kembalikan URL m3u8-nya.
     * Polling tiap 500 ms, timeout 15 detik (diperpanjang sekali 15 detik kalau masih di tantangan Cloudflare).
     * Return null kalau timeout / diblokir. Throw IOException kalau init() belum dipanggil.
     * server: kalau bukan default ("kuramadrive") ikut ditempel sebagai query ?C2XAPerzX1BM7V9=<server> (best effort).
     */
    suspend fun getStreamUrl(animeId: String, slug: String, ep: String, server: String = KuramaConfig.DEFAULT_SERVER): String? =
        mutex.withLock {
            requireInit()
            val url = episodeUrl(animeId, slug, ep, server)
            Log.d(TAG, "getStreamUrl: $url")
            try {
                navigate(url)
                var deadline = System.currentTimeMillis() + TIMEOUT_MS
                var extended = false
                var inChallenge = false
                while (true) {
                    val p = probe()
                    if (p != null) {
                        inChallenge = isChallengeTitle(p.optString("t"))
                        val h = p.optString("h")
                        if (!inChallenge && h.isNotBlank()) {
                            Log.d(TAG, "ketemu lewat polling DOM")
                            return@withLock absolute(h, url)
                        }
                    }
                    if (!inChallenge) {
                        hlsFromJs?.let { Log.d(TAG, "ketemu lewat bridge"); return@withLock absolute(it, url) }
                        sniffedM3u8?.let { Log.d(TAG, "ketemu lewat sniff jaringan"); return@withLock it }
                    }
                    if (System.currentTimeMillis() >= deadline) {
                        if (inChallenge && !extended) {
                            extended = true
                            deadline += CF_EXTRA_MS
                            Log.d(TAG, "masih tantangan Cloudflare, tunggu +${CF_EXTRA_MS / 1000}s")
                        } else break
                    }
                    delay(POLL_MS)
                }
                Log.d(TAG, "timeout: data-hls-src nggak muncul (cloudflare=$inChallenge) untuk $url")
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "getStreamUrl gagal: ${e.message}")
                null
            } finally {
                blank()
            }
        }

    /**
     * Ambil HTML halaman lewat WebView (browser asli, lolos tantangan Cloudflare). Dipakai KuramanimeScraper sebagai
     * cadangan kalau OkHttp ditolak. Return null kalau gagal/timeout. Throw IOException kalau init() belum dipanggil.
     */
    suspend fun fetchHtml(url: String, timeoutMs: Long = HTML_TIMEOUT_MS): String? = mutex.withLock {
        requireInit()
        Log.d(TAG, "fetchHtml: $url")
        try {
            navigate(url)
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                val p = probe()
                if (p != null && p.optString("l").startsWith("http") && !isChallengeTitle(p.optString("t")) && p.optString("r") == "complete") {
                    val html = jsString(evalJs("document.documentElement.outerHTML", 10_000L))
                    if (html != null && html.length > 500) return@withLock html
                }
                delay(POLL_MS)
            }
            Log.d(TAG, "fetchHtml timeout: $url")
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "fetchHtml gagal: ${e.message}")
            null
        } finally {
            blank()
        }
    }

    /** Cookie milik WebView untuk sebuah URL (kalau CDN stream menolak ExoPlayer tanpa cookie, tempel ke header Cookie). */
    fun cookiesFor(url: String): String? = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

    // ---------------------------------------------------------------- internal

    private fun requireInit() {
        if (appCtx == null) throw IOException("KuramanimeWebView belum di-init (panggil KuramanimeWebView.init(ctx) di Application/Activity)")
    }

    /** Bersihkan status sesi lalu mulai muat URL (di main thread). */
    private suspend fun navigate(url: String) = withContext(Dispatchers.Main) {
        val v = ensureView() ?: throw IOException("WebView gagal dibuat")
        hlsFromJs = null
        sniffedM3u8 = null
        v.stopLoading()
        v.loadUrl(url)
    }

    /** Kosongkan halaman setelah selesai supaya player/JS situs berhenti makan bandwidth. */
    private fun blank() {
        main.post { webView?.loadUrl("about:blank") }
    }

    /** Jalankan JS di WebView, balikannya string JSON mentah (atau null kalau timeout/WebView sudah hancur). */
    private suspend fun evalJs(code: String, timeoutMs: Long = 3_000L): String? = withTimeoutOrNull(timeoutMs) {
        withContext(Dispatchers.Main) {
            val v = webView
            if (v == null) null
            else suspendCancellableCoroutine<String?> { c ->
                v.evaluateJavascript(code) { r -> if (c.isActive) c.resume(r) }
            }
        }
    }

    /** Hasil evaluateJavascript berupa JSON; ambil nilai string-nya (null kalau bukan string). */
    private fun jsString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching { JSONTokener(raw).nextValue() }.getOrNull() as? String
    }

    /** Baca keadaan halaman: {t: judul, r: readyState, h: data-hls-src}. */
    private suspend fun probe(): JSONObject? {
        val s = jsString(evalJs(PROBE_JS)) ?: return null
        return runCatching { JSONObject(s) }.getOrNull()
    }

    /** Judul khas halaman tantangan Cloudflare. */
    private fun isChallengeTitle(title: String): Boolean {
        val t = title.lowercase()
        return t.contains("just a moment") || t.contains("attention required") || t.contains("tunggu sebentar") ||
            t.contains("checking your browser") || t.contains("verifying you are human")
    }

    private fun seg(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun episodeUrl(animeId: String, slug: String, ep: String, server: String): String {
        val base = "${KuramaConfig.BASE}/anime/${seg(animeId)}/${seg(slug)}/episode/${seg(ep)}"
        return if (server.isBlank() || server == KuramaConfig.DEFAULT_SERVER) base else "$base?${KuramaConfig.SERVER_PARAM}=${seg(server)}"
    }

    /** data-hls-src kadang relatif ("/x.m3u8" atau "//cdn/x.m3u8"): jadikan URL absolut. */
    private fun absolute(src: String, base: String): String {
        val s = src.trim()
        if (s.startsWith("http://") || s.startsWith("https://")) return s
        return runCatching { URI(base).resolve(s).toString() }.getOrElse { KuramaConfig.BASE + (if (s.startsWith("/")) s else "/$s") }
    }
}
