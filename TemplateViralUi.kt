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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.OutputStream

private const val TV_ORIGIN = "https://templateviral.web.id"
private val TV_TABS = listOf("Semua", "Lainnya", "Template saya")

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
setInterval(function(){document.querySelectorAll('button').forEach(function(b){if(getComputedStyle(b).backgroundColor==='rgb(215, 255, 58)'){b.style.setProperty('background','#fff','important');b.style.setProperty('color','#000','important')}})},700);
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

/** Kartu template yang sedang dirender situs (cover /api/t/{id}/cover.webp). */
private const val TV_CARDS = """(function(){var o=[];document.querySelectorAll('img[src*="/api/t/"]').forEach(function(i){var m=i.src.match(/\/api\/t\/([^\/]+)\/cover/);if(m)o.push({i:m[1],t:(i.alt||'').replace(/\s*\((preset Alight Motion|template CapCut)\)\s*$/,''),c:i.src})});return JSON.stringify(o)})()"""

private fun tvTab(tab: Int) = "(function(){var p=['Semua','Unreviewed','Template saya'][$tab];var b=[].slice.call(document.querySelectorAll('button,[role=tab]')).filter(function(e){return e.textContent.trim().indexOf(p)===0})[0];if(!b)return 0;b.click();return 1})()"

/** Isi input milik React (cari / tempel link), lalu opsional tekan tombol. */
private fun tvType(hint: String, value: String, button: String = "") =
    "(function(){var i=document.querySelector('input[placeholder^=\"$hint\"]');if(!i)return 0;" +
    "Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(i,${JSONObject.quote(value)});i.dispatchEvent(new Event('input',{bubbles:true}));" +
    "var t='$button';if(t)setTimeout(function(){var b=[].slice.call(document.querySelectorAll('button')).filter(function(e){return e.textContent.trim()===t})[0];if(b)b.click()},400);return 1})()"

@Composable
private fun TvField(value: String, hint: String, action: String, onValue: (String) -> Unit, onGo: () -> Unit) {
    Row(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(18.dp), 0.07f).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value, onValue, modifier = Modifier.weight(1f), singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp), cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { onGo() }),
            decorationBox = { inner -> if (value.isEmpty()) Text(hint, color = MgMuted, fontSize = 14.sp); inner() }
        )
        Spacer(Modifier.width(8.dp))
        MgChip(action, false, onGo)
    }
}

/**
 * Situs Template Viral jalan sebagai "mesin" di belakang layar; katalog, cari, tempel link dan Template saya
 * digambar native. Halaman web hanya dimunculkan untuk editor/ekspor (atau melihat proses impor link).
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun TemplateViralApp(onClose: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableIntStateOf(0) }   // naik tiap halaman selesai dimuat
    var showWeb by remember { mutableStateOf(false) }
    var inEditor by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<NovelItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val pending = remember { arrayOfNulls<ValueCallback<Array<Uri>>>(1) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val clip = r.data?.clipData
        val uris = if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
        else WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)
        pending[0]?.onReceiveValue(uris); pending[0] = null
    }

    fun home() { inEditor = false; showWeb = false; ready = 0; web?.loadUrl("$TV_ORIGIN/id") }
    fun back() {
        when {
            inEditor -> home()
            showWeb -> showWeb = false
            else -> onClose()
        }
    }
    BackHandler { back() }

    // baca kartu dari halaman tiap 1,2 detik
    LaunchedEffect(ready, tab, submitted, inEditor) {
        if (inEditor) return@LaunchedEffect
        items = emptyList(); loading = true; error = ""
        if (ready == 0) { delay(30_000); if (items.isEmpty()) { loading = false; error = "Situs tidak merespons. Cek internet." }; return@LaunchedEffect }
        val w = web ?: return@LaunchedEffect
        delay(800)
        w.evaluateJavascript(tvTab(tab), null)
        delay(500)
        w.evaluateJavascript(tvType("Cari judul", submitted), null)
        delay(1500)
        val found = LinkedHashMap<String, NovelItem>()
        var ticks = 0
        while (true) {
            w.evaluateJavascript(TV_CARDS) { raw ->
                runCatching {
                    val arr = JSONArray(JSONTokener(raw).nextValue() as String)
                    for (k in 0 until arr.length()) {
                        val o = arr.getJSONObject(k)
                        val id = o.getString("i")
                        found[id] = NovelItem(id, o.getString("t").ifBlank { "Template $id" }, "/id/t/$id", o.getString("c"))
                    }
                    if (found.size != items.size) items = found.values.toList()
                }
            }
            if (++ticks > 6 || items.isNotEmpty()) loading = false
            delay(1200)
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        // mesin web: selalu terpasang (supaya situs tetap merender), ditutup katalog native
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { back() }
                Text("Template Viral", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                MgIcon(Icons.Rounded.Refresh) { web?.reload() }
            }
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
                            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                                if (!req.isForMainFrame) return false
                                if (req.url.scheme == "https" && req.url.host == "templateviral.web.id") return false
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, req.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                return true
                            }
                            override fun onPageFinished(v: WebView, url: String) { v.evaluateJavascript(TV_INJECT, null); ready++ }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                                pending[0]?.onReceiveValue(null)
                                pending[0] = cb
                                val intent = params.createIntent().putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                                return runCatching { picker.launch(intent); true }.getOrElse { pending[0] = null; false }
                            }
                        }
                        loadUrl("$TV_ORIGIN/id")
                        web = this
                    }
                },
                onRelease = { pending[0]?.onReceiveValue(null); pending[0] = null; web = null; it.destroy() }
            )
        }
        if (!showWeb) NovelGridScreen(
            title = "Template Viral", sub = "CapCut & Alight Motion",
            items = items, loading = loading, loadingMore = false, canMore = tab != 2 && items.isNotEmpty(), error = error,
            emptyText = if (tab == 2) "Belum ada template. Tempel link di atas." else "Tidak ada template.",
            onBack = onClose,
            onOpen = { inEditor = true; showWeb = true; web?.loadUrl(TV_ORIGIN + it.url) },
            onMore = {
                web?.evaluateJavascript("window.scrollTo(0,document.body.scrollHeight);[].slice.call(document.querySelectorAll('button')).forEach(function(b){if(/lainnya|lebih banyak/i.test(b.textContent))b.click()})", null)
            },
            onRetry = { home() }
        ) {
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TvField(link, "Tempel link CapCut / AM / TikTok", "Buat", { link = it }) {
                    val v = link.trim()
                    if (v.isNotEmpty()) scope.launch {
                        web?.evaluateJavascript(tvType("Tempel link", v, "Buat template"), null)
                        link = ""; showWeb = true   // proses & pilihan hasil impor terlihat di sini; Back = kembali
                        delay(600)
                        web?.evaluateJavascript("window.scrollTo(0,0)", null)
                    }
                }
                TvField(query, "Cari judul, lagu, atau teks", "Cari", { query = it }) { submitted = query.trim() }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(TV_TABS) { i, t -> MgChip(t, i == tab) { tab = i } }
                }
            }
        }
    }
}
