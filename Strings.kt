package com.lexiaa.music

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Performa APLIKASI (diatur di Profil > Pengaturan > Performa aplikasi). Satu nilai dipakai semua layar:
 * 0 = Rendah (animasi & efek dikurangi/dimatikan, HP lebih lancar), 1 = Standar (bawaan), 2 = Tinggi (paling halus).
 * Nilainya sama dengan Store.appMode. Kualitas audio diatur terpisah lewat Store.audioMode (Performa lagu).
 */
object Perf {
    var mode by mutableIntStateOf(1)
    val low: Boolean get() = mode == 0
    val high: Boolean get() = mode == 2
}

class LangOpt(val code: String, val name: String)

/** Bahasa aplikasi. Kunci terjemahan = teks Indonesia aslinya; "Lexiaa Music" sengaja tidak diterjemahkan. */
object Lang {
    val all = listOf(
        LangOpt("id", "Bahasa Indonesia"),
        LangOpt("en", "English"),
        LangOpt("ms", "Bahasa Melayu"),
        LangOpt("es", "Español"),
        LangOpt("ja", "日本語")
    )
    private const val KEY = "app_lang"
    var code by mutableStateOf("id"); private set
    fun load(sp: SharedPreferences) { code = sp.getString(KEY, "id")?.takeIf { c -> all.any { it.code == c } } ?: "id" }
    fun choose(sp: SharedPreferences, c: String) { code = c; sp.edit().putString(KEY, c).apply() }
    fun index(c: String) = all.indexOfFirst { it.code == c }.coerceAtLeast(0)
}

/** Terjemahkan teks Indonesia ke bahasa terpilih. Teks yang belum ada terjemahannya tampil apa adanya. */
fun tx(s: String): String {
    val i = Lang.index(Lang.code)
    if (i == 0) return s
    val l = D[s] ?: return s
    return l.getOrNull(i - 1) ?: l.firstOrNull() ?: s
}

/** Sama seperti tx, tapi isi {nama} diganti nilainya. Contoh: txf("{n} lagu", "n" to 5) */
fun txf(s: String, vararg a: Pair<String, Any>): String {
    var r = tx(s)
    a.forEach { r = r.replace("{" + it.first + "}", it.second.toString()) }
    return r
}

// urutan: English, Melayu, Español, 日本語
private val D: Map<String, List<String>> = mapOf(
    // ---- navigasi ----
    // ---- manga ----
    "Lanjut baca" to listOf("Continue reading", "Sambung baca", "Seguir leyendo", "続きを読む"),
    "Update terbaru" to listOf("Latest updates", "Kemas kini terbaru", "Últimas actualizaciones", "最新の更新"),
    "Belum ada update." to listOf("No updates yet.", "Belum ada kemas kini.", "Aún no hay actualizaciones.", "更新はまだありません。"),
    "Acak buat lu" to listOf("Random picks", "Pilihan rawak", "Selección aleatoria", "ランダムおすすめ"),
    "Populer" to listOf("Popular", "Popular", "Popular", "人気"),
    "Populer baru" to listOf("Popular new titles", "Popular baharu", "Nuevos populares", "人気の新作"),
    "Rating tertinggi" to listOf("Top rated", "Penilaian tertinggi", "Mejor valorados", "高評価"),
    "Baru ditambahkan" to listOf("Recently added", "Baru ditambah", "Añadidos recientemente", "最近追加"),
    "Sumber: MangaDex & Komiku. Bab dibaca langsung dari server sumbernya." to listOf("Sources: MangaDex & Komiku. Chapters are read straight from the source servers.", "Sumber: MangaDex & Komiku. Bab dibaca terus dari pelayan sumber.", "Fuentes: MangaDex y Komiku. Los capítulos se leen directamente desde los servidores de origen.", "ソース: MangaDex と Komiku。チャプターは各ソースのサーバーから直接読み込まれます。"),
    "Gagal memuat manga" to listOf("Couldn't load manga", "Gagal memuatkan manga", "No se pudo cargar el manga", "マンガを読み込めませんでした"),
    "Cek internet lu dulu, lalu coba lagi." to listOf("Check your internet, then try again.", "Semak internet anda, kemudian cuba lagi.", "Revisa tu internet y vuelve a intentarlo.", "ネット接続を確認してもう一度お試しください。"),
    "Cari manga, manhwa, manhua…" to listOf("Search manga, manhwa, manhua…", "Cari manga, manhwa, manhua…", "Buscar manga, manhwa, manhua…", "マンガ・マンファ・マンファを検索…"),
    "Ketik judul buat mulai nyari" to listOf("Type a title to start searching", "Taip tajuk untuk mula mencari", "Escribe un título para buscar", "タイトルを入力して検索"),
    "Pustaka manga" to listOf("Manga library", "Pustaka manga", "Biblioteca de manga", "マンガライブラリ"),
    "Belum ada manga tersimpan. Buka satu manga lalu ketuk ikon simpan." to listOf("No saved manga yet. Open one and tap the bookmark icon.", "Belum ada manga disimpan. Buka satu manga dan ketik ikon simpan.", "Aún no hay manga guardados. Abre uno y toca el icono de guardar.", "保存したマンガはありません。作品を開いて保存アイコンをタップしてください。"),
    "Belum ada riwayat baca." to listOf("No reading history yet.", "Belum ada sejarah bacaan.", "Aún no hay historial de lectura.", "閲覧履歴はまだありません。"),
    "Hapus riwayat baca?" to listOf("Clear reading history?", "Padam sejarah bacaan?", "¿Borrar historial de lectura?", "閲覧履歴を削除しますか？"),
    "Daftar riwayat manga bakal dikosongin. Manga tersimpan nggak ikut kehapus." to listOf("Your manga history will be emptied. Saved manga stay.", "Sejarah manga akan dikosongkan. Manga disimpan kekal.", "Se vaciará el historial. Los manga guardados se conservan.", "履歴は空になります。保存したマンガは残ります。"),
    "Pengaturan manga" to listOf("Manga settings", "Tetapan manga", "Ajustes de manga", "マンガ設定"),
    "Mode baca" to listOf("Reading mode", "Mod bacaan", "Modo de lectura", "閲覧モード"),
    "Gulir" to listOf("Scroll", "Tatal", "Desplazar", "スクロール"),
    "Halaman" to listOf("Pages", "Halaman", "Páginas", "ページ"),
    "Manga (RTL)" to listOf("Manga (RTL)", "Manga (RTL)", "Manga (RTL)", "マンガ (右→左)"),
    "Gulir ke bawah terus, cocok buat manhwa/webtoon." to listOf("Keep scrolling down. Great for manhwa/webtoons.", "Tatal ke bawah terus. Sesuai untuk manhwa/webtoon.", "Desplázate hacia abajo. Ideal para manhwa/webtoons.", "下へスクロール。マンファ/ウェブトゥーン向け。"),
    "Geser kiri ke kanan, satu halaman satu layar." to listOf("Swipe left to right, one page per screen.", "Leret kiri ke kanan, satu halaman satu skrin.", "Desliza de izquierda a derecha, una página por pantalla.", "左から右へスワイプ、1画面1ページ。"),
    "Geser kanan ke kiri, urutan baca manga Jepang." to listOf("Swipe right to left, Japanese manga order.", "Leret kanan ke kiri, susunan manga Jepun.", "Desliza de derecha a izquierda, orden del manga japonés.", "右から左へスワイプ、日本のマンガの読み順。"),
    "Gambar dikompres, lebih irit kuota" to listOf("Compressed images, saves data", "Imej dimampatkan, jimat data", "Imágenes comprimidas, ahorra datos", "画像を圧縮してデータ節約"),
    "Bahasa bab" to listOf("Chapter language", "Bahasa bab", "Idioma de capítulos", "チャプターの言語"),
    "Judul yang nggak ada di bahasa ini otomatis diambil dari Komiku (Indonesia)." to listOf("Titles missing in this language are automatically pulled from Komiku (Indonesian).", "Tajuk yang tiada dalam bahasa ini diambil secara automatik daripada Komiku (Indonesia).", "Los títulos que no existen en este idioma se toman automáticamente de Komiku (indonesio).", "この言語にない作品は Komiku（インドネシア語）から自動で取得されます。"),
    "hal {n}" to listOf("p. {n}", "hlm. {n}", "pág. {n}", "{n}ページ"),
    "baru saja" to listOf("just now", "baru sahaja", "ahora", "たった今"),
    "mnt" to listOf("min", "min", "min", "分"),
    "jam" to listOf("h", "j", "h", "時間"),
    "hr" to listOf("d", "h", "d", "日"),
    "bln" to listOf("mo", "bln", "m", "か月"),
    "thn" to listOf("y", "thn", "a", "年"),
    "Lanjut" to listOf("Continue", "Sambung", "Seguir", "続き"),
    "Mulai baca" to listOf("Start reading", "Mula baca", "Empezar a leer", "読み始める"),
    "Memuat bab…" to listOf("Loading chapters…", "Memuatkan bab…", "Cargando capítulos…", "チャプターを読み込み中…"),
    "Belum ada bab" to listOf("No chapters yet", "Belum ada bab", "Aún no hay capítulos", "チャプターなし"),
    "Tutup" to listOf("Close", "Tutup", "Cerrar", "閉じる"),
    "Selengkapnya" to listOf("Read more", "Selengkapnya", "Leer más", "もっと見る"),
    "Bab" to listOf("Chapters", "Bab", "Capítulos", "チャプター"),
    "{n} bab" to listOf("{n} chapters", "{n} bab", "{n} capítulos", "{n}チャプター"),
    "Gagal memuat daftar bab." to listOf("Couldn't load chapters.", "Gagal memuatkan senarai bab.", "No se pudieron cargar los capítulos.", "チャプターを読み込めませんでした。"),
    "Belum ada bab di bahasa ini." to listOf("No chapters in this language yet.", "Belum ada bab dalam bahasa ini.", "Aún no hay capítulos en este idioma.", "この言語のチャプターはまだありません。"),
    "Ganti bahasa bab" to listOf("Change chapter language", "Tukar bahasa bab", "Cambiar idioma", "言語を変更"),
    "Berjalan" to listOf("Ongoing", "Sedang berjalan", "En curso", "連載中"),
    "Tamat" to listOf("Completed", "Tamat", "Finalizado", "完結"),
    "Hiatus" to listOf("Hiatus", "Hiatus", "Hiatus", "休載中"),
    "Dibatalkan" to listOf("Cancelled", "Dibatalkan", "Cancelado", "打ち切り"),
    "Memuat halaman…" to listOf("Loading pages…", "Memuatkan halaman…", "Cargando páginas…", "ページを読み込み中…"),
    "Gagal memuat halaman." to listOf("Couldn't load pages.", "Gagal memuatkan halaman.", "No se pudieron cargar las páginas.", "ページを読み込めませんでした。"),
    "Bab ini nggak punya halaman." to listOf("This chapter has no pages.", "Bab ini tiada halaman.", "Este capítulo no tiene páginas.", "このチャプターにはページがありません。"),
    "Gagal memuat. Ketuk buat ulang." to listOf("Failed to load. Tap to retry.", "Gagal dimuat. Ketik untuk cuba lagi.", "Error al cargar. Toca para reintentar.", "読み込み失敗。タップで再試行。"),
    "Bab selesai" to listOf("Chapter finished", "Bab selesai", "Capítulo terminado", "チャプター終了"),
    "Bab berikutnya" to listOf("Next chapter", "Bab seterusnya", "Siguiente capítulo", "次のチャプター"),
    "Ini bab terakhir yang tersedia." to listOf("This is the latest available chapter.", "Ini bab terkini yang ada.", "Este es el último capítulo disponible.", "これが最新のチャプターです。"),
    "Bab sebelumnya" to listOf("Previous chapter", "Bab sebelumnya", "Capítulo anterior", "前のチャプター"),
    "Baca Manga" to listOf("Read Manga", "Baca Manga", "Leer Manga", "マンガを読む"),
    "Beranda" to listOf("Home", "Utama", "Inicio", "ホーム"),
    "Cari" to listOf("Search", "Cari", "Buscar", "検索"),
    "Koleksi" to listOf("Collection", "Koleksi", "Colección", "コレクション"),
    "Profil" to listOf("Profile", "Profil", "Perfil", "プロフィール"),
    "Tentang" to listOf("About", "Tentang", "Acerca de", "概要"),
    // ---- beranda ----
    "Pagi, bre" to listOf("Good morning", "Selamat pagi", "Buenos días", "おはよう"),
    "Siang, bre" to listOf("Good afternoon", "Selamat tengah hari", "Buenas tardes", "こんにちは"),
    "Sore, bre" to listOf("Good evening", "Selamat petang", "Buenas tardes", "こんばんは"),
    "Malem, bre" to listOf("Good night", "Selamat malam", "Buenas noches", "こんばんは"),
    "Gagal loading lagu. Cek internet lu dulu ya." to listOf("Couldn't load songs. Check your connection.", "Gagal memuatkan lagu. Semak sambungan internet.", "No se pudieron cargar las canciones. Revisa tu conexión.", "曲を読み込めませんでした。接続を確認してください。"),
    "Lanjutin" to listOf("Keep listening", "Teruskan", "Continuar", "続きを聴く"),
    "Pilihan buat lu" to listOf("Picked for you", "Pilihan untuk anda", "Elegido para ti", "あなたへのおすすめ"),
    "Andalan lu" to listOf("Your favorites", "Kegemaran anda", "Tus favoritas", "お気に入り"),
    "Artis andalan lu" to listOf("Your top artists", "Artis kegemaran anda", "Tus artistas favoritos", "お気に入りのアーティスト"),
    "Rilis baru" to listOf("New releases", "Keluaran baharu", "Novedades", "新着"),
    "Lagi trending \uD83D\uDD25" to listOf("Trending now \uD83D\uDD25", "Sedang trending \uD83D\uDD25", "Tendencias \uD83D\uDD25", "急上昇 \uD83D\uDD25"),
    "Mirip dengan" to listOf("Similar to", "Serupa dengan", "Similar a", "似ているアーティスト"),
    "Mix lagu" to listOf("Song mix", "Campuran lagu", "Mezcla de canciones", "ミックス"),
    " hari beruntun" to listOf(" day streak", " hari berturut-turut", " días seguidos", " 日連続"),
    "Pulihin" to listOf("Restore", "Pulihkan", "Recuperar", "復元"),
    "Api mati. Streak {n} hari masih bisa diselamatin (sisa {r}/3 minggu ini)" to listOf("Flame is out. Your {n}-day streak can still be saved ({r}/3 left this week)", "Api padam. Streak {n} hari masih boleh diselamatkan (baki {r}/3 minggu ini)", "La llama se apagó. Aún puedes salvar tu racha de {n} días (quedan {r}/3 esta semana)", "炎が消えました。{n}日の記録はまだ復元できます(今週あと{r}/3回)"),
    "Api mati. Jatah pemulihan minggu ini abis" to listOf("Flame is out. No restores left this week", "Api padam. Jatah pemulihan minggu ini habis", "La llama se apagó. No quedan recuperaciones esta semana", "炎が消えました。今週の復元回数を使い切りました"),
    "Api nyala · hari ini {c}/3 lagu" to listOf("Flame is lit · {c}/3 songs today", "Api menyala · hari ini {c}/3 lagu", "Llama encendida · hoy {c}/3 canciones", "炎が点灯中 · 今日 {c}/3曲"),
    "Api nyala di hari ke-3 · hari ini {c}/3 lagu" to listOf("Flame lights on day 3 · {c}/3 songs today", "Api menyala pada hari ke-3 · hari ini {c}/3 lagu", "La llama se enciende el día 3 · hoy {c}/3 canciones", "3日目に点灯 · 今日 {c}/3曲"),
    "Muter 3 lagu sehari · hari ini {c}/3" to listOf("Play 3 songs a day · {c}/3 today", "Mainkan 3 lagu sehari · hari ini {c}/3", "Escucha 3 canciones al día · hoy {c}/3", "1日3曲を再生 · 今日 {c}/3"),
    // ---- cari ----
    "Cari lagu, album, artis…" to listOf("Search songs, albums, artists…", "Cari lagu, album, artis…", "Buscar canciones, álbumes, artistas…", "曲、アルバム、アーティストを検索…"),
    "Terakhir diputar" to listOf("Recently played", "Terakhir dimainkan", "Reproducido recientemente", "最近再生した曲"),
    "Paling sering diputar" to listOf("Most played", "Paling kerap dimainkan", "Más reproducidas", "よく聴く曲"),
    "Artis favorit" to listOf("Favorite artists", "Artis kegemaran", "Artistas favoritos", "お気に入りのアーティスト"),
    "Jelajahi" to listOf("Explore", "Teroka", "Explorar", "探す"),
    "Jelajahi semua" to listOf("Browse all", "Layari semua", "Explorar todo", "すべて見る"),
    "Mood dan genre" to listOf("Mood & genre", "Mood dan genre", "Estado de ánimo y género", "ムードとジャンル"),
    "Tangga lagu" to listOf("Charts", "Carta lagu", "Listas de éxitos", "チャート"),
    "Baru dicari" to listOf("Recent searches", "Carian terkini", "Búsquedas recientes", "最近の検索"),
    "Hapus semua" to listOf("Clear all", "Padam semua", "Borrar todo", "すべて削除"),
    "Artis" to listOf("Artists", "Artis", "Artistas", "アーティスト"),
    "Lagu" to listOf("Songs", "Lagu", "Canciones", "曲"),
    "Ketik judul lagu atau nama artis, terus pilih. Lagu yang lu pilih bakal nongol di sini." to listOf("Type a song title or artist name, then pick one. Your picks will show up here.", "Taip tajuk lagu atau nama artis, kemudian pilih. Pilihan anda akan muncul di sini.", "Escribe el título de una canción o un artista y elige. Tus elecciones aparecerán aquí.", "曲名またはアーティスト名を入力して選択すると、ここに表示されます。"),
    "Nggak ada hasil" to listOf("No results", "Tiada hasil", "Sin resultados", "結果がありません"),
    "Religi" to listOf("Religious", "Keagamaan", "Religioso", "宗教"),
    "Akustik" to listOf("Acoustic", "Akustik", "Acústico", "アコースティック"),
    "Galau" to listOf("Heartbreak", "Galau", "Desamor", "失恋"),
    "Dangdut" to listOf("Dangdut", "Dangdut", "Dangdut", "ダンドゥット"),
    // ---- pemutar ----
    "Antrean" to listOf("Queue", "Giliran", "Cola", "キュー"),
    "Lirik" to listOf("Lyrics", "Lirik", "Letra", "歌詞"),
    "Sedang diputar" to listOf("Now playing", "Sedang dimainkan", "Reproduciendo", "再生中"),
    "Tambah ke playlist" to listOf("Add to playlist", "Tambah ke senarai main", "Añadir a lista", "プレイリストに追加"),
    "Kecepatan" to listOf("Speed", "Kelajuan", "Velocidad", "速度"),
    "Masuk dengan Google" to listOf("Sign in with Google", "Log masuk dengan Google", "Iniciar sesión con Google", "Googleでログイン"),
    "Disukai & playlist" to listOf("Likes & playlists", "Disukai & senarai main", "Me gusta y listas", "お気に入りとプレイリスト"),
    "Sinkron antar HP" to listOf("Sync across devices", "Segerak antara peranti", "Sincroniza entre dispositivos", "端末間で同期"),
    "Riwayat, manga & anime" to listOf("History, manga & anime", "Sejarah, manga & anime", "Historial, manga y anime", "履歴・マンガ・アニメ"),
    "Lagi muter" to listOf("Now playing", "Sedang dimainkan", "Reproduciendo", "再生中"),
    "Belum ada lagu yang muter nih" to listOf("Nothing is playing yet", "Belum ada lagu dimainkan", "No hay nada en reproducción", "再生中の曲はありません"),
    // ---- dialog ----
    "Nama playlist" to listOf("Playlist name", "Nama senarai main", "Nombre de la playlist", "プレイリスト名"),
    "Batal" to listOf("Cancel", "Batal", "Cancelar", "キャンセル"),
    "Batalin" to listOf("Stop", "Hentikan", "Detener", "中止"),
    "Hapus" to listOf("Delete", "Padam", "Eliminar", "削除"),
    "Tambahin ke…" to listOf("Add to…", "Tambah ke…", "Añadir a…", "追加先…"),
    "Favorit" to listOf("Favorites", "Kegemaran", "Favoritos", "お気に入り"),
    "Lagu yang lu sukain" to listOf("Songs you like", "Lagu yang anda suka", "Canciones que te gustan", "好きな曲"),
    "Buat playlist baru" to listOf("Create new playlist", "Cipta senarai main baharu", "Crear playlist nueva", "新しいプレイリストを作成"),
    "Buat" to listOf("Create", "Cipta", "Crear", "作成"),
    "Putar abis ini" to listOf("Play next", "Main seterusnya", "Reproducir a continuación", "次に再生"),
    "Ke antrean" to listOf("Add to queue", "Ke giliran", "A la cola", "キューに追加"),
    "Selesai" to listOf("Done", "Selesai", "Listo", "完了"),
    "Masuk ke " to listOf("Added to ", "Ditambah ke ", "Añadida a ", "追加しました: "),
    "Kecepatan putar" to listOf("Playback speed", "Kelajuan main", "Velocidad de reproducción", "再生速度"),
    "Suara tetap normal, nggak jadi cempreng." to listOf("The pitch stays normal.", "Nada suara kekal normal.", "El tono se mantiene normal.", "音程は変わりません。"),
    "Beres" to listOf("Done", "Siap", "Hecho", "OK"),
    "Balikin ke 1x" to listOf("Reset to 1x", "Set semula ke 1x", "Restablecer a 1x", "1xに戻す"),
    "Import dari Spotify" to listOf("Import from Spotify", "Import dari Spotify", "Importar de Spotify", "Spotifyからインポート"),
    "Pindahin playlist lu ke sini lewat link" to listOf("Bring your playlist here with a link", "Pindahkan senarai main anda ke sini melalui pautan", "Trae tu playlist aquí con un enlace", "リンクでプレイリストを移行"),
    "Tempel link playlist atau album Spotify (harus publik)." to listOf("Paste a Spotify playlist or album link (must be public).", "Tampal pautan senarai main atau album Spotify (mesti awam).", "Pega un enlace de playlist o álbum de Spotify (debe ser público).", "Spotifyのプレイリストまたはアルバムのリンクを貼り付けてください(公開のもの)。"),
    "Tempel dari clipboard" to listOf("Paste from clipboard", "Tampal dari papan keratan", "Pegar del portapapeles", "クリップボードから貼り付け"),
    "Maksimal sekitar 100 lagu per link." to listOf("Up to about 100 songs per link.", "Maksimum sekitar 100 lagu setiap pautan.", "Máximo unas 100 canciones por enlace.", "1リンクにつき最大約100曲。"),
    "Jangan ditutup dulu ya, bentar lagi kelar." to listOf("Please keep this open, almost done.", "Jangan tutup dahulu, hampir siap.", "No cierres esto, casi termina.", "閉じずにお待ちください。もうすぐ完了します。"),
    "Import" to listOf("Import", "Import", "Importar", "インポート"),
    "Coba lagi" to listOf("Try again", "Cuba lagi", "Reintentar", "再試行"),
    "Hapus unduhan?" to listOf("Remove download?", "Padam muat turun?", "¿Eliminar descarga?", "ダウンロードを削除しますか?"),
    "\"{t}\" dihapus dari unduhan. Lagunya masih bisa diputar lewat internet." to listOf("\"{t}\" will be removed from downloads. You can still stream it online.", "\"{t}\" dipadam daripada muat turun. Lagu masih boleh dimainkan melalui internet.", "\"{t}\" se eliminará de las descargas. Aún podrás reproducirla en línea.", "「{t}」をダウンロードから削除します。ネット経由では引き続き再生できます。"),
    "Hapus playlist?" to listOf("Delete playlist?", "Padam senarai main?", "¿Eliminar playlist?", "プレイリストを削除しますか?"),
    "\"{t}\" bakal dihapus. Lagunya nggak ikut kehapus dari tempat lain kok." to listOf("\"{t}\" will be deleted. The songs stay available elsewhere.", "\"{t}\" akan dipadam. Lagu tidak dipadam dari tempat lain.", "\"{t}\" se eliminará. Las canciones seguirán en otros lugares.", "「{t}」を削除します。曲は他の場所には残ります。"),
    "Ganti nama playlist" to listOf("Rename playlist", "Namakan semula senarai main", "Renombrar playlist", "プレイリスト名を変更"),
    "Simpan" to listOf("Save", "Simpan", "Guardar", "保存"),
    "Playlist baru" to listOf("New playlist", "Senarai main baharu", "Nueva playlist", "新しいプレイリスト"),
    // ---- artis & album ----
    "Diikuti" to listOf("Following", "Diikuti", "Siguiendo", "フォロー中"),
    "Ikuti" to listOf("Follow", "Ikuti", "Seguir", "フォロー"),
    "Lagu teratas" to listOf("Top songs", "Lagu teratas", "Canciones destacadas", "人気曲"),
    "Lagunya nggak ketemu. Cek internet lu ya." to listOf("No songs found. Check your connection.", "Lagu tidak ditemui. Semak sambungan internet.", "No se encontraron canciones. Revisa tu conexión.", "曲が見つかりません。接続を確認してください。"),
    "Tampilkan lebih sedikit" to listOf("Show less", "Papar kurang", "Mostrar menos", "表示を減らす"),
    "Tampilkan semua" to listOf("Show all", "Papar semua", "Mostrar todo", "すべて表示"),
    "Album" to listOf("Albums", "Album", "Álbumes", "アルバム"),
    "Video" to listOf("Videos", "Video", "Vídeos", "動画"),
    "Penggemar mungkin juga suka" to listOf("Fans might also like", "Peminat mungkin turut suka", "A los fans también les gusta", "ファンにおすすめ"),
    "Lagu album-nya nggak kebuka. Cek internet lu ya." to listOf("Couldn't open the album tracks. Check your connection.", "Lagu album tidak dapat dibuka. Semak sambungan internet.", "No se pudieron abrir las pistas. Revisa tu conexión.", "アルバムの曲を開けません。接続を確認してください。"),
    "Simpan album" to listOf("Save album", "Simpan album", "Guardar álbum", "アルバムを保存"),
    "Tersimpan" to listOf("Saved", "Disimpan", "Guardado", "保存済み"),
    // ---- koleksi ----
    "Semua musik lu, rapi di satu tempat" to listOf("All your music, neatly in one place", "Semua muzik anda, kemas di satu tempat", "Toda tu música, en un solo lugar", "あなたの音楽をひとつにまとめて"),
    "Disukai" to listOf("Liked", "Disukai", "Me gusta", "お気に入り"),
    "Diunduh" to listOf("Downloaded", "Dimuat turun", "Descargado", "ダウンロード済み"),
    "Playlist" to listOf("Playlists", "Senarai main", "Playlists", "プレイリスト"),
    "{n} lagu" to listOf("{n} songs", "{n} lagu", "{n} canciones", "{n}曲"),
    "{n} playlist" to listOf("{n} playlists", "{n} senarai main", "{n} playlists", "{n}件のプレイリスト"),
    "{n} album" to listOf("{n} albums", "{n} album", "{n} álbumes", "{n}枚のアルバム"),
    "{n} artis" to listOf("{n} artists", "{n} artis", "{n} artistas", "{n}組のアーティスト"),
    "Belum ada lagu yang disukai. Pencet ♡ di lagu mana aja." to listOf("No liked songs yet. Tap ♡ on any song.", "Belum ada lagu yang disukai. Tekan ♡ pada mana-mana lagu.", "Aún no hay canciones que te gusten. Toca ♡ en cualquiera.", "お気に入りの曲はまだありません。曲の♡をタップしてください。"),
    "Belum ada lagu yang diunduh. Buka pemutar, lalu pencet ikon unduh buat dengerin tanpa internet." to listOf("No downloads yet. Open the player and tap the download icon to listen offline.", "Belum ada lagu dimuat turun. Buka pemain dan tekan ikon muat turun untuk dengar tanpa internet.", "Aún no hay descargas. Abre el reproductor y toca el icono de descarga para escuchar sin conexión.", "ダウンロードした曲はまだありません。プレーヤーでダウンロードアイコンをタップすると、オフラインで聴けます。"),
    "Belum ada lagu tersimpan. Suka, unduh, atau masukin ke playlist dulu." to listOf("No saved songs yet. Like, download or add songs to a playlist first.", "Belum ada lagu disimpan. Suka, muat turun atau tambah ke senarai main dahulu.", "Aún no hay canciones guardadas. Dale me gusta, descarga o añade a una playlist.", "保存した曲はまだありません。お気に入り、ダウンロード、プレイリスト追加をしてみましょう。"),
    "Belum ada playlist nih. Pencet + di atas, atau pencet ikon playlist di lagu mana aja." to listOf("No playlists yet. Tap + above, or tap the playlist icon on any song.", "Belum ada senarai main. Tekan + di atas, atau ikon senarai main pada mana-mana lagu.", "Aún no hay playlists. Toca + arriba o el icono de playlist en cualquier canción.", "プレイリストはまだありません。上の+か、曲のプレイリストアイコンをタップしてください。"),
    "Belum ada album tersimpan. Buka album, lalu pencet tombol simpan." to listOf("No saved albums yet. Open an album and tap the save button.", "Belum ada album disimpan. Buka album dan tekan butang simpan.", "Aún no hay álbumes guardados. Abre un álbum y toca guardar.", "保存したアルバムはまだありません。アルバムを開いて保存ボタンをタップしてください。"),
    "Belum ada artis yang diikuti. Buka halaman artis, lalu pencet Ikuti." to listOf("You're not following any artists yet. Open an artist page and tap Follow.", "Belum mengikuti mana-mana artis. Buka halaman artis dan tekan Ikuti.", "Aún no sigues a ningún artista. Abre la página de un artista y toca Seguir.", "フォロー中のアーティストはまだいません。アーティストのページで「フォロー」をタップしてください。"),
    "Playlist-nya masih kosong. Pencet ikon playlist di lagu mana aja buat nambahin." to listOf("This playlist is empty. Tap the playlist icon on any song to add it.", "Senarai main ini kosong. Tekan ikon senarai main pada mana-mana lagu untuk menambah.", "La playlist está vacía. Toca el icono de playlist en una canción para añadirla.", "このプレイリストは空です。曲のプレイリストアイコンから追加できます。"),
    "Putar semua" to listOf("Play all", "Main semua", "Reproducir todo", "すべて再生"),
    "Acak" to listOf("Shuffle", "Rawak", "Aleatorio", "シャッフル"),
    // ---- profil ----
    "Riwayat" to listOf("History", "Sejarah", "Historial", "履歴"),
    "Kenali musik" to listOf("Identify music", "Kenali muzik", "Reconocer música", "曲を認識"),
    "Cari lewat suara atau potongan lirik" to listOf("Search by voice or lyrics", "Cari melalui suara atau lirik", "Busca por voz o letra", "音声や歌詞で検索"),
    "Mode Game" to listOf("Game Mode", "Mod Permainan", "Modo Juego", "ゲームモード"),
    "Aktif" to listOf("On", "Aktif", "Activado", "オン"),
    "Mati" to listOf("Off", "Mati", "Desactivado", "オフ"),
    "Pengaturan" to listOf("Settings", "Tetapan", "Ajustes", "設定"),
    "Tema" to listOf("Theme", "Tema", "Tema", "テーマ"),
    "Tampilan" to listOf("Appearance", "Paparan", "Apariencia", "外観"),
    "Klasik" to listOf("Classic", "Klasik", "Clásico", "クラシック"),
    "Gelap dengan kartu solid. Tampilan bawaan." to listOf("Dark with solid cards. The default look.", "Gelap dengan kad pepejal. Paparan asal.", "Oscuro con tarjetas sólidas. El aspecto por defecto.", "ソリッドなカードのダーク表示。標準の見た目です。"),
    "Kaca tipis, bersih, minimalis." to listOf("Thin glass, clean, minimal.", "Kaca nipis, bersih, minimalis.", "Cristal fino, limpio y minimalista.", "薄いガラス調。すっきりしたミニマルデザイン。"),
    "Tema berlaku di seluruh aplikasi: Beranda, Cari, Koleksi, Profil, dan Tentang." to listOf("The theme applies across the whole app: Home, Search, Library, Profile and About.", "Tema digunakan di seluruh aplikasi: Utama, Cari, Koleksi, Profil dan Perihal.", "El tema se aplica a toda la app: Inicio, Buscar, Colección, Perfil y Acerca de.", "テーマはアプリ全体に適用されます：ホーム、検索、コレクション、プロフィール、アプリについて。"),
    "Performa dan bahasa" to listOf("Performance and language", "Prestasi dan bahasa", "Rendimiento e idioma", "パフォーマンスと言語"),
    "Versi, update, developer" to listOf("Version, updates, developer", "Versi, kemas kini, pembangun", "Versión, actualizaciones, desarrollador", "バージョン、アップデート、開発者"),
    "Belum ada riwayat muter." to listOf("No listening history yet.", "Belum ada sejarah dengar.", "Aún no hay historial.", "再生履歴はまだありません。"),
    "Hapus riwayat?" to listOf("Clear history?", "Padam sejarah?", "¿Borrar historial?", "履歴を削除しますか?"),
    "Semua riwayat muter lu bakal ilang." to listOf("All your listening history will be removed.", "Semua sejarah dengar anda akan hilang.", "Se borrará todo tu historial.", "再生履歴がすべて消えます。"),
    "Musik otomatis pas main" to listOf("Auto music while gaming", "Muzik automatik semasa bermain", "Música automática al jugar", "ゲーム中に自動で音楽"),
    "Pop up pilih musik muncul pas game kebuka" to listOf("A music picker pops up when a game opens", "Pop timbul pilihan muzik apabila permainan dibuka", "Aparece un selector de música al abrir un juego", "ゲームを開くと音楽の選択画面が表示されます"),
    "Akses pemakaian" to listOf("Usage access", "Akses penggunaan", "Acceso de uso", "使用状況へのアクセス"),
    "buat deteksi game lu kebuka" to listOf("to detect when a game opens", "untuk mengesan permainan dibuka", "para detectar cuándo se abre un juego", "ゲームの起動を検出するため"),
    "Tampil di atas app lain" to listOf("Display over other apps", "Paparan di atas apl lain", "Mostrar sobre otras apps", "他のアプリの上に表示"),
    "buat munculin pop up" to listOf("to show the pop-up", "untuk memaparkan pop timbul", "para mostrar la ventana emergente", "ポップアップを表示するため"),
    "Izinin" to listOf("Allow", "Benarkan", "Permitir", "許可"),
    "Nyalain dua izin di atas dulu, baru Mode Game bisa jalan." to listOf("Turn on both permissions above first, then Game Mode can work.", "Hidupkan dua kebenaran di atas dahulu supaya Mod Permainan berfungsi.", "Activa primero los dos permisos de arriba para usar el Modo Juego.", "先に上の2つの権限をオンにすると、ゲームモードが使えます。"),
    "Game yang dipantau" to listOf("Monitored games", "Permainan dipantau", "Juegos monitorizados", "監視するゲーム"),
    "Pop up muncul tiap lu buka game. Musik berhenti sendiri kalau game ditutup (di-swipe dari recent apps)." to listOf("The pop-up appears every time you open a game. Music stops by itself when the game is closed (swiped from recent apps).", "Pop timbul muncul setiap kali anda buka permainan. Muzik berhenti sendiri apabila permainan ditutup (dileret dari apl terkini).", "La ventana aparece cada vez que abres un juego. La música se detiene al cerrar el juego (deslizar en apps recientes).", "ゲームを開くたびにポップアップが表示されます。ゲームを終了すると(最近のアプリからスワイプ)音楽も止まります。"),
    // ---- pengaturan ----
    "Performa aplikasi" to listOf("App performance", "Prestasi aplikasi", "Rendimiento de la app", "アプリのパフォーマンス"),
    "Hemat" to listOf("Saver", "Jimat", "Ahorro", "省電力"),
    "Rendah" to listOf("Low", "Rendah", "Bajo", "低"),
    "Hemat data" to listOf("Data saver", "Jimat data", "Ahorro de datos", "データ節約"),
    "Performa lagu" to listOf("Song performance", "Prestasi lagu", "Rendimiento de canciones", "曲のパフォーマンス"),
    "Animasi dan efek dikurangi atau dimatikan, cover dikecilin. HP jadi lebih lancar, cocok buat HP RAM kecil." to listOf("Animations and effects are reduced or turned off and covers are smaller. Smoother on low-RAM phones.", "Animasi dan kesan dikurangkan atau dimatikan, kulit dikecilkan. Telefon lebih lancar.", "Animaciones y efectos reducidos o desactivados, portadas más pequeñas. Más fluido en móviles con poca RAM.", "アニメーションと効果を減らすかオフにし、カバーを小さくします。RAMが少ない端末でも快適です。"),
    "Animasi paling halus dan cover paling tajam. Kualitas tampilan tertinggi, tapi lebih boros RAM dan baterai." to listOf("Smoothest animations and sharpest covers. Best visuals, but uses more RAM and battery.", "Animasi paling halus dan kulit paling tajam. Lebih banyak guna RAM dan bateri.", "Animaciones más fluidas y portadas más nítidas. Usa más RAM y batería.", "最も滑らかなアニメーションと高精細なカバー。RAMとバッテリーを多く使います。"),
    "Seimbang: animasi dan efek normal. Ini bawaannya." to listOf("Balanced: normal animations and effects. This is the default.", "Seimbang: animasi dan kesan biasa. Ini lalai.", "Equilibrado: animaciones y efectos normales. Es el valor por defecto.", "バランス型：通常のアニメーションと効果。初期設定です。"),
    "Kualitas audio sekitar 48 kbps. Paling irit kuota." to listOf("Audio quality around 48 kbps. Uses the least data.", "Kualiti audio sekitar 48 kbps. Paling jimat data.", "Calidad de audio de unos 48 kbps. Gasta menos datos.", "音質は約48kbps。データ使用量が最小です。"),
    "Kualitas audio paling jernih. Lebih boros kuota." to listOf("Clearest audio quality. Uses more data.", "Kualiti audio paling jelas. Lebih banyak guna data.", "La mejor calidad de audio. Gasta más datos.", "最高の音質。データ使用量は多めです。"),
    "Kualitas audio sekitar 128 kbps. Ini bawaannya." to listOf("Audio quality around 128 kbps. This is the default.", "Kualiti audio sekitar 128 kbps. Ini lalai.", "Calidad de audio de unos 128 kbps. Es el valor por defecto.", "音質は約128kbps。初期設定です。"),
    "Semua" to listOf("All", "Semua", "Todo", "すべて"),
    "Judul" to listOf("Title", "Tajuk", "Título", "タイトル"),
    "Tanggal ditambahkan" to listOf("Date added", "Tarikh ditambah", "Fecha de adición", "追加日"),
    "Cari di koleksi" to listOf("Search collection", "Cari dalam koleksi", "Buscar en la colección", "コレクション内を検索"),
    "Top 50 kamu" to listOf("Your top 50", "50 teratas anda", "Tu top 50", "あなたのトップ50"),
    "Nggak ada yang cocok." to listOf("No matches.", "Tiada yang sepadan.", "Sin coincidencias.", "一致する項目がありません。"),
    "Standar" to listOf("Standard", "Standard", "Estándar", "標準"),
    "Tinggi" to listOf("High", "Tinggi", "Alto", "高品質"),
    "Untuk HP RAM kecil" to listOf("For phones with low RAM", "Untuk telefon RAM kecil", "Para móviles con poca RAM", "RAMが少ない端末向け"),
    "Untuk HP RAM standar" to listOf("For phones with standard RAM", "Untuk telefon RAM standard", "Para móviles con RAM estándar", "標準的なRAMの端末向け"),
    "Untuk HP RAM besar, kualitas tertinggi" to listOf("For phones with high RAM, best quality", "Untuk telefon RAM besar, kualiti terbaik", "Para móviles con mucha RAM, máxima calidad", "RAMが多い端末向け、最高品質"),
    "Animasi dimatiin, efek loading dikurangin, cover dikecilin, dan kualitas audio sekitar 48 kbps. Paling ringan buat HP RAM kecil dan paling irit kuota." to listOf("Animations off, lighter loading effects, smaller covers and about 48 kbps audio. Lightest on low-RAM phones and saves the most data.", "Animasi dimatikan, kesan memuat dikurangkan, kulit dikecilkan dan audio sekitar 48 kbps. Paling ringan untuk telefon RAM kecil dan jimat data.", "Animaciones desactivadas, efectos de carga reducidos, portadas más pequeñas y audio de unos 48 kbps. Lo más ligero y el menor consumo de datos.", "アニメーションをオフ、読み込み効果を軽く、カバーを小さく、音質は約48kbps。RAMが少ない端末で最も軽く、通信量も節約できます。"),
    "Seimbang: animasi normal, kualitas audio sekitar 128 kbps. Ini bawaannya." to listOf("Balanced: normal animations and about 128 kbps audio. This is the default.", "Seimbang: animasi biasa dan audio sekitar 128 kbps. Ini tetapan lalai.", "Equilibrado: animaciones normales y audio de unos 128 kbps. Es el valor predeterminado.", "バランス型:標準のアニメーションと約128kbpsの音質。初期設定です。"),
    "Animasi paling halus, cover paling tajam, dan kualitas audio paling jernih. Lebih boros RAM, baterai, dan kuota." to listOf("Smoothest animations, sharpest covers and the clearest audio. Uses more RAM, battery and data.", "Animasi paling lancar, kulit paling tajam dan audio paling jernih. Guna lebih banyak RAM, bateri dan data.", "Animaciones más fluidas, portadas más nítidas y el audio más claro. Usa más RAM, batería y datos.", "最も滑らかなアニメーション、鮮明なカバー、クリアな音質。RAM、バッテリー、通信量を多く使います。"),
    "Lagu yang udah pernah diputar disimpen sementara (maks 300 MB) biar nggak download ulang." to listOf("Songs you've played are cached (up to 300 MB) so they don't download again.", "Lagu yang pernah dimainkan disimpan sementara (maks 300 MB) supaya tidak dimuat turun semula.", "Las canciones reproducidas se guardan en caché (hasta 300 MB) para no descargarlas de nuevo.", "再生した曲は一時保存(最大300MB)され、再ダウンロードを防ぎます。"),
    "Bahasa" to listOf("Language", "Bahasa", "Idioma", "言語"),
    "Teks di aplikasi ikut berubah. Nama Lexiaa Music tetap sama." to listOf("App text changes to match. The Lexiaa Music name stays the same.", "Teks dalam aplikasi turut berubah. Nama Lexiaa Music kekal sama.", "El texto de la app cambia en consecuencia. El nombre Lexiaa Music no cambia.", "アプリ内の文字が切り替わります。Lexiaa Musicの名前は変わりません。"),
    // ---- about ----
    "Cek update" to listOf("Check for updates", "Semak kemas kini", "Buscar actualizaciones", "アップデートを確認"),
    "Kabarin kalau ada update" to listOf("Notify me about updates", "Beritahu jika ada kemas kini", "Avisarme de actualizaciones", "アップデートを通知"),
    "Dicek tiap lu buka app" to listOf("Checked every time you open the app", "Disemak setiap kali anda buka apl", "Se comprueba cada vez que abres la app", "アプリを開くたびに確認します"),
    "Lu udah pake versi terbaru" to listOf("You're on the latest version", "Anda menggunakan versi terkini", "Tienes la última versión", "最新バージョンです"),
    "Ada versi baru: " to listOf("New version: ", "Versi baharu: ", "Nueva versión: ", "新しいバージョン: "),
    "Download" to listOf("Download", "Muat turun", "Descargar", "ダウンロード"),
    "Belum ada update" to listOf("No updates yet", "Belum ada kemas kini", "Aún no hay actualizaciones", "アップデートはまだありません"),
    "Gagal ngecek update, cek koneksi lu dulu" to listOf("Couldn't check for updates. Check your connection.", "Gagal menyemak kemas kini. Semak sambungan anda.", "No se pudo buscar actualizaciones. Revisa tu conexión.", "アップデートを確認できませんでした。接続を確認してください。"),
    "Developer" to listOf("Developer", "Pembangun", "Desarrollador", "開発者"),
    "Medsos" to listOf("Social media", "Media sosial", "Redes sociales", "SNS"),
    " · buat dipake pribadi" to listOf(" · for personal use", " · untuk kegunaan peribadi", " · para uso personal", " · 個人利用向け"),
    "Nggak bisa buka link-nya" to listOf("Couldn't open the link", "Tidak dapat membuka pautan", "No se pudo abrir el enlace", "リンクを開けません"),
    // ---- toast ----
    "Sudah diunduh. Hapus lewat Koleksi › Diunduh." to listOf("Already downloaded. Remove it from Collection › Downloaded.", "Sudah dimuat turun. Padam melalui Koleksi › Dimuat turun.", "Ya descargada. Elimínala en Colección › Descargado.", "ダウンロード済みです。コレクション › ダウンロード済みから削除できます。"),
    "Unduhan dibatalkan" to listOf("Download cancelled", "Muat turun dibatalkan", "Descarga cancelada", "ダウンロードを中止しました"),
    "Udah masuk antrean" to listOf("Added to queue", "Sudah masuk giliran", "Añadida a la cola", "キューに追加しました"),
    "Bakal muter abis ini" to listOf("Will play next", "Akan dimainkan seterusnya", "Sonará a continuación", "次に再生します")
)
