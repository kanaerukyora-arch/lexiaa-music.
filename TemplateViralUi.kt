package com.lexiaa.music

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Base64
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.OutputStream

private const val TV_ORIGIN = "https://templateviral.web.id"
private val TV_TABS = listOf("Semua" to "/id", "Alight Motion" to "/id/alight-motion", "CapCut" to "/id/capcut")

/** Samakan tampilan situs dengan Lexiaa + tangkap unduhan blob: (WebView tidak bisa mengunduhnya sendiri). */
private const val TV_INJECT = """(function(){
if(window.__lx)return;window.__lx=1;
var s=document.createElement('style');
s.textContent='header.fixed.top-0,footer,.tv-ruler-strip{display:none!important}'
+'html,body,#root{background:#080B12!important}'
+'main{padding-top:8px!important}'
+'[class*="bg-[#09090a]"]{background-color:#080B12!important}'
+'[class*="bg-[#141417]"],[class*="bg-[#1a1a1d]"],.tv-pop{background-color:#151B2B!important}'
+'[class*="bg-[#d7ff3a]"]{background-color:#fff!important;color:#000!important}'
+'[class*="text-[#d7ff3a]"]{color:#9AB7FF!important}'
+'[class*="border-[#d7ff3a]"]{border-color:rgba(255,255,255,.3)!important}'
+'button,input{border-radius:18px!important}';
document.head.appendChild(s);
function save(a){
  var h=a.href||'';if(h.indexOf('blob:')!==0)return false;
  var name=a.getAttribute('download')||'template-viral.mp4';
  fetch(h).then(function(r){return r.blob()}).then(function(b){
    var id=String(Date.now()),pos=0,step=524288;
    LexSave.begin(id,name,b.type||'video/mp4');
    (function next(){
      if(pos>=b.size){LexSave.end(id);return}
      var f=new FileReader();
      f.onload=function(){LexSave.chunk(id,f.result.split(',')[1]);pos+=step;next()};
      f.onerror=function(){LexSave.fail(id)};
      f.readAsDataURL(b.slice(pos,pos+step));
    })();
  }).catch(function(){LexSave.fail('')});
  return true;
}
var click=HTMLAnchorElement.prototype.click;
HTMLAnchorElement.prototype.click=function(){if(!save(this))click.call(this)};
document.addEventListener('click',function(e){var a=e.target.closest&&e.target.closest('a[download]');if(a&&save(a))e.preventDefault()},true);
})()"""

/** Menerima potongan file dari halaman lalu menulisnya ke folder Download. Hanya dipakai oleh halaman Template Viral. */
private class TvSaver(private val ctx: Context, private val toast: (String) -> Unit) {
    private class Job(val out: OutputStream, val done: (Boolean) -> Unit)
    private val jobs = HashMap<String, Job>()

    @JavascriptInterface
    fun begin(id: String, name: String, mime: String) {
        runCatching {
            val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            if (Build.VERSION.SDK_INT >= 29) {
                val cr = ctx.contentResolver
                val values = ContentValues().apply {
                    put("_display_name", safe); put("mime_type", mime.substringBefore(';'))
                    put("relative_path", Environment.DIRECTORY_DOWNLOADS + "/Lexiaa"); put("is_pending", 1)
                }
                val uri = cr.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                jobs[id] = Job(cr.openOutputStream(uri)!!) { ok ->
                    if (ok) cr.update(uri, ContentValues().apply { put("is_pending", 0) }, null, null)
                    else cr.delete(uri, null, null)
                }
            } else {
                // Android 9 ke bawah: folder milik aplikasi (tanpa izin penyimpanan)
                val f = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), safe)
                jobs[id] = Job(f.outputStream()) { ok -> if (!ok) f.delete() }
            }
            toast("Menyimpan video…")
        }.onFailure { toast("Gagal menyimpan video") }
    }

    @JavascriptInterface
    fun chunk(id: String, data: String) {
        val j = jobs[id] ?: return
        runCatching { j.out.write(Base64.decode(data, Base64.DEFAULT)) }.onFailure { fail(id) }
    }

    @JavascriptInterface
    fun end(id: String) {
        val j = jobs.remove(id) ?: return
        val ok = runCatching { j.out.close(); j.done(true) }.isSuccess
        toast(if (ok) "Video tersimpan di folder Download" else "Gagal menyimpan video")
    }

    @JavascriptInterface
    fun fail(id: String) {
        jobs.remove(id)?.let { runCatching { it.out.close(); it.done(false) } }
        toast("Gagal menyimpan video")
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun TvWeb(path: String, onClose: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val pending = remember { arrayOfNulls<ValueCallback<Array<Uri>>>(1) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val clip = r.data?.clipData
        val uris = if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
        else WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)
        pending[0]?.onReceiveValue(uris); pending[0] = null
    }

    fun back() { val w = web; if (w != null && w.canGoBack()) w.goBack() else onClose() }
    BackHandler { back() }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.25f to Bg, 1f to Bg)).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { back() }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text("Template Viral", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text("CapCut & Alight Motion", color = MgMuted, fontSize = 12.sp, maxLines = 1)
            }
            MgIcon(Icons.Rounded.Refresh) { failed = false; web?.reload() }
        }
        Spacer(Modifier.height(10.dp))
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp), color = Color.White)
        if (failed) Text("Gagal memuat. Cek internet lalu tekan tombol muat ulang.", color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(20.dp))
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    val view = this
                    setBackgroundColor(Color(0xFF080B12).toArgb())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.userAgentString = settings.userAgentString.replace("; wv", "")
                    addJavascriptInterface(TvSaver(ctx.applicationContext) { m -> view.post { Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show() } }, "LexSave")
                    webViewClient = object : WebViewClient() {
                        // hanya situs Template Viral yang dibuka di sini (jembatan simpan file tidak boleh kena situs lain)
                        override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                            if (!req.isForMainFrame) return false
                            if (req.url.scheme == "https" && req.url.host == "templateviral.web.id") return false
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, req.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            return true
                        }
                        override fun onPageFinished(v: WebView, url: String) { v.evaluateJavascript(TV_INJECT, null) }
                        override fun onReceivedError(v: WebView, req: WebResourceRequest, e: WebResourceError) { if (req.isForMainFrame) failed = true }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(v: WebView, p: Int) { progress = p; if (p > 60) v.evaluateJavascript(TV_INJECT, null) }
                        override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                            pending[0]?.onReceiveValue(null)
                            pending[0] = cb
                            val intent = params.createIntent().putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                            return runCatching { picker.launch(intent); true }.getOrElse { pending[0] = null; false }
                        }
                    }
                    loadUrl(TV_ORIGIN + path)
                    web = this
                }
            },
            onRelease = { pending[0]?.onReceiveValue(null); pending[0] = null; web = null; it.destroy() }
        )
    }
}

/** Daftar template diambil dari HTML server situs (tautan /t/{id}); cover dari /api/t/{id}/cover.webp. */
private suspend fun tvCatalog(path: String): List<NovelItem> = withContext(Dispatchers.IO) {
    val doc = Jsoup.connect(TV_ORIGIN + path).userAgent("Mozilla/5.0 (Linux; Android 14) Chrome/124.0 Mobile").timeout(20_000).get()
    doc.select("a[href*=/t/]").mapNotNull { a ->
        val id = Regex("/t/(\\d+)").find(a.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
        val title = a.text().ifBlank { a.selectFirst("img")?.attr("alt").orEmpty() }.ifBlank { "Template $id" }
        NovelItem(id, title, "/id/t/$id", "$TV_ORIGIN/api/t/$id/cover.webp?w=sm")
    }.distinctBy { it.id }
}

/** Katalog native (gaya Lexiaa Novel); editor & ekspor tetap memakai halaman situs. */
@Composable
fun TemplateViralApp(onClose: () -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<NovelItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(tab, retry) {
        loading = true; error = ""; items = emptyList()
        try { items = tvCatalog(TV_TABS[tab].second) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Gagal memuat template" }
        loading = false
    }
    val path = open
    if (path != null) { TvWeb(path) { open = null }; return }
    BackHandler { onClose() }
    Box(Modifier.fillMaxSize().background(Bg)) {
        NovelGridScreen(
            title = "Template Viral", sub = "CapCut & Alight Motion",
            items = items.filter { it.title.contains(query.trim(), true) },
            loading = loading, loadingMore = false, canMore = false, error = error,
            emptyText = "Tidak ada template.", onBack = onClose, onOpen = { open = it.url },
            onMore = {}, onRetry = { retry++ }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                NovelSearchField(query, { query = it }, {})
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(TV_TABS) { i, t -> MgChip(t.first, i == tab) { tab = i } }
                    item { MgChip("Tempel link", false) { open = "/id" } }
                    item { MgChip("Template saya", false) { open = "/id?kind=mine" } }
                }
            }
        }
    }
}
