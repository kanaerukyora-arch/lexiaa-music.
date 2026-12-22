package com.lexiaa.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Muted = Color(0xFFB0B5C4)
private val Pink = Color(0xFFFF5C7A)
private val Faint = Color(0xFF7A8196)

/** Tampilan daftar di Koleksi: urutan, cari, dan grid/daftar. Dipegang LibNav biar nggak reset pas pindah tab. */
class LibView {
    var sort by mutableIntStateOf(0)            // 0 tanggal ditambahkan, 1 judul
    var reversed by mutableStateOf(false)       // false = terbaru dulu / A-Z
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var grid by mutableStateOf(false)

    fun <T> arrange(list: List<T>, title: (T) -> String, sub: (T) -> String = { "" }): List<T> {
        val q = query.trim()
        var l = if (q.isEmpty()) list else list.filter { title(it).contains(q, true) || sub(it).contains(q, true) }
        if (sort == 1) l = l.sortedBy { title(it).lowercase() }
        return if (reversed) l.reversed() else l
    }
}

/** Posisi di dalam tab Koleksi. Dipegang App supaya tombol back HP bisa mundur satu langkah. */
class LibNav {
    var section by mutableIntStateOf(-1)            // -1 = halaman utama Koleksi
    var playlistId by mutableStateOf<String?>(null) // playlist yang lagi dibuka
    var tab by mutableIntStateOf(0)                 // filter: 0 Semua, 1 Playlist, 2 Lagu, 3 Album, 4 Artis
    val view = LibView()
    val canBack: Boolean get() = section >= 0
    fun back() { playlistId = null; section = -1 }
    fun reset() { section = -1; playlistId = null }
    fun openPlaylist(id: String) { playlistId = id; section = S_PLAYLIST }
}

private const val S_FAV = 0
private const val S_DOWN = 1
private const val S_TOP = 2
private const val S_PLAYLIST = 3

@Composable
fun LibraryScreen(ctrl: PlayerController, store: Store, nav: LibNav) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to TopTint, 0.3f to Bg, 1f to Bg))) {
        AnimatedContent(
            targetState = nav.section,
            transitionSpec = {
                if (Perf.low) fadeIn(tween(90)) togetherWith fadeOut(tween(60))
                else {
                    val d = if (Perf.high) 320 else 260
                    if (targetState >= 0)
                        (slideInHorizontally(tween(d)) { it / 5 } + fadeIn(tween(d))) togetherWith (fadeOut(tween(140)))
                    else
                        fadeIn(tween(d)) togetherWith (slideOutHorizontally(tween(d)) { it / 5 } + fadeOut(tween(160)))
                }
            },
            label = "koleksi"
        ) { s ->
            when (s) {
                S_FAV -> SongSection("Disukai", store.favs.toList(), "Belum ada lagu yang disukai. Pencet ♡ di lagu mana aja.", ctrl, store, nav)
                S_DOWN -> DownloadSection(ctrl, store, nav)
                S_TOP -> SongSection("Top 50 kamu", store.mostPlayed(50), "Belum ada lagu yang sering diputar. Putar beberapa lagu dulu.", ctrl, store, nav)
                S_PLAYLIST -> {
                    val p = nav.playlistId?.let { store.playlist(it) }
                    if (p != null) PlaylistDetail(p, ctrl, store, nav) else CollectionHome(ctrl, store, nav)
                }
                else -> CollectionHome(ctrl, store, nav)
            }
        }
    }
}

// ------------------------------------------------------------------ halaman utama Koleksi

private val Tabs = listOf("Semua", "Playlist", "Lagu", "Album", "Artis")

private class LibItem(
    val key: String, val title: String, val sub: String,
    val art: @Composable (Modifier, Boolean) -> Unit, // (modifier, tampilanGrid)
    val onRemove: (() -> Unit)? = null, val onClick: () -> Unit
)

@Composable
private fun CollectionHome(ctrl: PlayerController, store: Store, nav: LibNav) {
    val v = nav.view
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 9.dp)) {
        Text(tx("Koleksi"), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.enter(0).padding(start = 68.dp, end = 20.dp))
        Spacer(Modifier.height(14.dp))
        Box(Modifier.enter(1)) { FilterTabs(nav.tab) { nav.tab = it } }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.enter(2)) { Toolbar(v) }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.weight(1f).enter(3)) {
            when (nav.tab) {
                1 -> PlaylistsBody(store, nav, v, onCreate = { creating = true }, onImport = { importing = true })
                2 -> SongsBody(ctrl, store, v)
                3 -> AlbumsBody(store, v)
                4 -> ArtistsBody(store, v)
                else -> AllBody(store, nav, v)
            }
        }
    }
    if (creating) NameDialog(tx("Playlist baru"), "", tx("Buat"), { store.createPlaylist(it); creating = false }, { creating = false })
    if (importing) SpotifyImportDialog(store) { importing = false }
}

/** Tab teks polos dengan garis bawah di yang aktif */
@Composable
private fun FilterTabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Tabs.forEachIndexed { i, name ->
            val sel = i == selected
            Column(Modifier.width(IntrinsicSize.Max).pressable(0.95f) { onSelect(i) }) {
                Text(tx(name), color = if (sel) Color.White else Muted, fontSize = 16.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(if (sel) Color.White else Color.Transparent))
            }
        }
    }
}

/** Baris alat: urutan (kiri), cari + grid/daftar (kanan), kolom cari muncul di bawahnya */
@Composable
private fun Toolbar(v: LibView) {
    var menu by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(v.searching) { if (v.searching) runCatching { focus.requestFocus() } }

    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Row(
                    Modifier.clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier.pressable(0.97f) { menu = true }.padding(start = 14.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tx(if (v.sort == 0) "Tanggal ditambahkan" else "Judul"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Muted, modifier = Modifier.padding(start = 2.dp).size(18.dp))
                    }
                    Box(
                        Modifier.pressable(0.9f) { v.reversed = !v.reversed }.padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
                    ) {
                        Icon(Icons.Outlined.ArrowDownward, null, tint = Color.White, modifier = Modifier.size(16.dp).rotate(if (v.reversed) 180f else 0f))
                    }
                }
                GlassMenu(menu, { menu = false }) {
                    GlassMenuItem(tx("Tanggal ditambahkan"), v.sort == 0) { v.sort = 0; menu = false }
                    GlassMenuItem(tx("Judul"), v.sort == 1) { v.sort = 1; menu = false }
                }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(40.dp).pressable(0.88f) { v.searching = !v.searching; if (!v.searching) v.query = "" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Search, null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Box(Modifier.size(40.dp).pressable(0.88f) { v.grid = !v.grid }, contentAlignment = Alignment.Center) {
                Icon(if (v.grid) Icons.Outlined.ViewList else Icons.Outlined.GridView, null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
        if (v.searching) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).surfaceCard(RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Search, null, tint = Muted, modifier = Modifier.size(20.dp))
                BasicTextField(
                    value = v.query, onValueChange = { v.query = it }, singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp).focusRequester(focus),
                    decorationBox = { inner ->
                        Box { if (v.query.isEmpty()) Text(tx("Cari di koleksi"), color = Faint, fontSize = 15.sp); inner() }
                    }
                )
            }
        }
    }
}

// ---- tab Semua: daftar Koleksi (Disukai, Diunduh, Top 50) + playlist

private class Entry(val id: Int, val title: String, val icon: ImageVector)

private val Entries = listOf(
    Entry(S_FAV, "Disukai", Icons.Filled.Favorite),
    Entry(S_DOWN, "Diunduh", Icons.Outlined.CloudDownload),
    Entry(S_TOP, "Top 50 kamu", Icons.Outlined.TrendingUp)
)

@Composable
private fun AllBody(store: Store, nav: LibNav, v: LibView) {
    // baris Koleksi cuma difilter pencarian; urutannya tetap (Disukai, Diunduh, Top 50)
    val entries = Entries.filter { v.query.isBlank() || tx(it.title).contains(v.query.trim(), true) }
    val playlists = v.arrange(store.playlists.toList(), { it.name })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 260.dp)) {
        item(key = "h-koleksi") { SectionTitle("Koleksi") }
        items(entries, key = { "e${it.id}" }) { e ->
            Row(
                Modifier.fillMaxWidth().pressable(0.98f) { nav.section = e.id }.padding(horizontal = 20.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(e.icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
                Text(tx(e.title), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(horizontal = 20.dp))
                Icon(Icons.Rounded.ChevronRight, null, tint = Muted, modifier = Modifier.size(22.dp))
            }
        }
        if (playlists.isNotEmpty()) {
            item(key = "h-playlist") { Spacer(Modifier.height(10.dp)); SectionTitle("Playlist") }
            items(playlists, key = { "p${it.id}" }) { p -> ItemRow(playlistItem(p, nav)) }
        }
    }
}

@Composable
private fun SectionTitle(key: String) {
    Text(tx(key), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}

// ---- builder item

private fun playlistItem(p: Playlist, nav: LibNav) = LibItem(
    "p${p.id}", p.name, txf("{n} lagu", "n" to p.songs.size),
    { m, _ -> Art(p.songs.firstOrNull() ?: Song("", ""), m, RoundedCornerShape(10.dp), 26.dp) }
) { nav.openPlaylist(p.id) }

// ---- tab Playlist

@Composable
private fun PlaylistsBody(store: Store, nav: LibNav, v: LibView, onCreate: () -> Unit, onImport: () -> Unit) {
    val list = v.arrange(store.playlists.toList(), { it.name })
    ItemsBody(
        items = list.map { playlistItem(it, nav) }, grid = v.grid,
        empty = if (store.playlists.isEmpty()) "Belum ada playlist nih. Buat dulu di atas, atau pencet ikon playlist di lagu mana aja." else "Nggak ada yang cocok.",
        header = {
            ActionRow(Icons.Outlined.Add, "Playlist baru", onCreate)
            ActionRow(Icons.Outlined.FileDownload, "Import dari Spotify", onImport)
        }
    )
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f) { onClick() }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
        Text(tx(label), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 14.dp))
    }
}

// ---- tab Lagu

@Composable
private fun SongsBody(ctrl: PlayerController, store: Store, v: LibView) {
    val songs = v.arrange(store.allSavedSongsRecent(), { it.title }, { it.artist })
    val empty = if (store.allSavedSongs().isEmpty()) "Belum ada lagu tersimpan. Suka, unduh, atau masukin ke playlist dulu." else "Nggak ada yang cocok."
    if (v.grid) {
        ItemsBody(
            items = songs.mapIndexed { i, s ->
                LibItem(s.id, s.title, s.artist, { m, _ -> Art(s, m, RoundedCornerShape(10.dp), 40.dp) }) { ctrl.playList(songs, i) }
            },
            grid = true, empty = empty
        )
    } else {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 260.dp)) {
            if (songs.isEmpty()) item { EmptyText(tx(empty), Modifier.padding(horizontal = 20.dp)) }
            itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
                Box(Modifier.padding(horizontal = 20.dp)) { SongRow(s, ctrl, store) { ctrl.playList(songs, i) } }
            }
        }
    }
}

// ---- tab Album

@Composable
private fun AlbumsBody(store: Store, v: LibView) {
    val go = LocalNav.current
    val albums = v.arrange(store.savedAlbums.toList(), { it.title }, { it.artist })
    ItemsBody(
        items = albums.map { a ->
            LibItem(a.url, a.title, a.artist,
                { m, _ -> Art(Song(a.title, a.artist, artUrl = a.thumb), m, RoundedCornerShape(10.dp), 40.dp) },
                onRemove = { store.toggleAlbum(a) }) { go.album(a) }
        },
        grid = v.grid,
        empty = if (store.savedAlbums.isEmpty()) "Belum ada album tersimpan. Buka album, lalu pencet tombol simpan." else "Nggak ada yang cocok."
    )
}

// ---- tab Artis

@Composable
private fun ArtistsBody(store: Store, v: LibView) {
    val go = LocalNav.current
    val names = v.arrange(store.followed.toList(), { it })
    ItemsBody(
        items = names.map { n ->
            LibItem(n, n, "", { m, g ->
                if (g) Box(m, contentAlignment = Alignment.Center) { ArtistAvatar(n, null, 112.dp) }
                else ArtistAvatar(n, null, 56.dp, m)
            }) { go.artist(n) }
        },
        grid = v.grid,
        empty = if (store.followed.isEmpty()) "Belum ada artis yang diikuti. Buka halaman artis, lalu pencet Ikuti." else "Nggak ada yang cocok."
    )
}

// ---- daftar generik (baris atau grid)

@Composable
private fun ItemsBody(items: List<LibItem>, grid: Boolean, empty: String, header: @Composable () -> Unit = {}) {
    if (grid) {
        LazyVerticalGrid(
            GridCells.Fixed(2), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 260.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { Column { header() } }
            if (items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyText(tx(empty), Modifier) }
            items(items, key = { it.key }) { GridCell(it) }
        }
    } else {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 260.dp)) {
            item { header() }
            if (items.isEmpty()) item { EmptyText(tx(empty), Modifier.padding(horizontal = 20.dp)) }
            items(items, key = { it.key }) { ItemRow(it) }
        }
    }
}

@Composable
private fun ItemRow(it: LibItem) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f) { it.onClick() }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        it.art(Modifier.size(56.dp), false)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(it.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (it.sub.isNotBlank()) Text(it.sub, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (it.onRemove != null) {
            Icon(Icons.Rounded.Close, null, tint = Faint, modifier = Modifier.size(20.dp).pressable(0.8f) { it.onRemove.invoke() })
        }
    }
}

@Composable
private fun GridCell(it: LibItem) {
    Column(Modifier.pressable(0.96f) { it.onClick() }) {
        Box {
            it.art(Modifier.fillMaxWidth().aspectRatio(1f), true)
            if (it.onRemove != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp).pressable(0.85f) { it.onRemove.invoke() }
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
            }
        }
        Text(it.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        if (it.sub.isNotBlank()) Text(it.sub, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------------ pembungkus halaman bagian

@Composable
private fun SectionFrame(
    title: String, subtitle: String?, nav: LibNav, onBack: () -> Unit = { nav.back() },
    actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp)) {
        Row(Modifier.enter(0), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onBack() }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, color = Muted, fontSize = 13.sp)
            }
            actions()
        }
        Column(Modifier.fillMaxSize().enter(1)) { content() }
    }
}

@Composable
private fun EmptyText(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = modifier.padding(top = 20.dp))
}

@Composable
private fun PlayBar(list: List<Song>, ctrl: PlayerController) {
    if (list.isEmpty()) return
    Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        PlayCircle(52.dp, Color.White, Color.Black) { ctrl.playList(list, 0) }
        Text(tx("Putar semua"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        PlayCircle(40.dp, CircleBtn, Color.White, Icons.Rounded.Shuffle) { ctrl.playList(list.shuffled(), 0) }
    }
}

// ------------------------------------------------------------------ Disukai & Lagu

@Composable
private fun SongSection(titleKey: String, list: List<Song>, emptyKey: String, ctrl: PlayerController, store: Store, nav: LibNav) {
    SectionFrame(tx(titleKey), txf("{n} lagu", "n" to list.size), nav) {
        if (list.isEmpty()) EmptyText(tx(emptyKey))
        PlayBar(list, ctrl)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 10.dp, bottom = 260.dp)) {
            itemsIndexed(list, key = { _, s -> s.id }) { i, s -> SongRow(s, ctrl, store) { ctrl.playList(list, i) } }
        }
    }
}

// ------------------------------------------------------------------ Diunduh

@Composable
private fun DownloadSection(ctrl: PlayerController, store: Store, nav: LibNav) {
    var removing by remember { mutableStateOf<Song?>(null) }
    val list = store.downloads.toList()
    SectionFrame(tx("Diunduh"), txf("{n} lagu", "n" to list.size), nav) {
        if (list.isEmpty()) EmptyText(tx("Belum ada lagu yang diunduh. Buka pemutar, lalu pencet ikon unduh buat dengerin tanpa internet."))
        PlayBar(list, ctrl)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 10.dp, bottom = 260.dp)) {
            itemsIndexed(list, key = { _, s -> s.id }) { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SongRow(s, ctrl, store) { ctrl.playList(list, i) } }
                    Icon(
                        Icons.Rounded.DeleteOutline, null, tint = Muted,
                        modifier = Modifier.padding(start = 6.dp).size(24.dp).pressable(0.8f) { removing = s }
                    )
                }
            }
        }
    }
    removing?.let { song ->
        ConfirmDialog(tx("Hapus unduhan?"), tx("\"{t}\" dihapus dari unduhan. Lagunya masih bisa diputar lewat internet.").replace("{t}", song.title), tx("Hapus"),
            { store.removeDownload(song.id); removing = null }, { removing = null })
    }
}

@Composable
private fun PlaylistDetail(p: Playlist, ctrl: PlayerController, store: Store, nav: LibNav) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    SectionFrame(p.name, txf("{n} lagu", "n" to p.songs.size), nav, actions = {
        RoundIcon(Icons.Rounded.Share) {
            // link playlist sementara YouTube (maks 50 lagu), bisa dipakai di bot: /play <link>
            val ids = p.songs.map { it.id }.filter { it.length == 11 }.take(50)
            if (ids.isNotEmpty()) {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString("https://www.youtube.com/watch_videos?video_ids=" + ids.joinToString(",")))
                android.widget.Toast.makeText(context, "Link playlist disalin (${ids.size} lagu)", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        Spacer(Modifier.width(8.dp))
        RoundIcon(Icons.Rounded.Edit) { renaming = true }
        Spacer(Modifier.width(8.dp))
        RoundIcon(Icons.Rounded.Delete) { deleting = true }
    }) {
        if (p.songs.isNotEmpty()) PlayBar(p.songs, ctrl)
        else EmptyText(tx("Playlist-nya masih kosong. Pencet ikon playlist di lagu mana aja buat nambahin."))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 260.dp)) {
            itemsIndexed(p.songs) { i, s ->
                val active = ctrl.current?.id == s.id
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).pressable(0.98f) { ctrl.playList(p.songs, i) }, verticalAlignment = Alignment.CenterVertically) {
                        Art(s, Modifier.size(50.dp), RoundedCornerShape(6.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(s.title, color = if (active) Pink else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Icon(Icons.Rounded.KeyboardArrowUp, null, tint = if (i > 0) Color(0xFF7A8196) else Color.Transparent,
                        modifier = Modifier.size(24.dp).pressable(0.8f) { if (i > 0) store.moveInPlaylist(p.id, i, i - 1) })
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = if (i < p.songs.lastIndex) Color(0xFF7A8196) else Color.Transparent,
                        modifier = Modifier.size(24.dp).pressable(0.8f) { if (i < p.songs.lastIndex) store.moveInPlaylist(p.id, i, i + 1) })
                    Icon(Icons.Rounded.Close, null, tint = Color(0xFF7A8196), modifier = Modifier.padding(start = 4.dp).size(20.dp).pressable(0.8f) { store.removeFromPlaylist(p.id, i) })
                }
            }
        }
    }
    if (renaming) NameDialog(tx("Ganti nama playlist"), p.name, tx("Simpan"), { store.renamePlaylist(p.id, it); renaming = false }, { renaming = false })
    if (deleting) ConfirmDialog(tx("Hapus playlist?"), tx("\"{t}\" bakal dihapus. Lagunya nggak ikut kehapus dari tempat lain kok.").replace("{t}", p.name), tx("Hapus"),
        { store.deletePlaylist(p.id); deleting = false; nav.reset() }, { deleting = false })
}

/** Tombol ikon bulat kecil (kembali / ubah / hapus), gaya sama dengan tombol putar di beranda */
@Composable
fun RoundIcon(icon: ImageVector, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).pressable(0.88f, onClick).clip(CircleShape).background(CircleBtn),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
}
