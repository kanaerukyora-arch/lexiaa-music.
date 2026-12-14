package com.lexiaa.music

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.*
import androidx.core.content.ContextCompat
import androidx.work.*
import java.util.concurrent.TimeUnit

/** Permintaan buka menu manga dari ketukan notifikasi */
val openMangaRequest = mutableStateOf(false)

/** Cek berkala chapter baru & judul baru (manga/manhwa/manhua). Cek pertama cuma mencatat, tanpa notif. */
class MangaUpdateWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val lang = MangaStore.get(ctx).lang
        val sp = ctx.getSharedPreferences("manga_notif", Context.MODE_PRIVATE)
        val chapters = runCatching {
            listOf("ja", "ko", "zh").flatMap { o ->
                MangaHub.latest(lang, if (o == "zh") listOf("zh", "zh-hk") else listOf(o), 20)
            }.map { Triple("${it.manga.id}|${it.chapter.num}", it.manga.title, "${it.chapter.label} ${it.manga.kind}") }
        }.getOrDefault(emptyList())
        val titles = runCatching {
            MangaDex.list(MQuery(order = "createdAt"), lang, 0, 20).items
                .map { Triple(it.id, it.title, "Judul baru ${it.kind}") }
        }.getOrDefault(emptyList())
        if (chapters.isEmpty() && titles.isEmpty()) return Result.retry()
        notifyNew(ctx, sp, "seenChapters", chapters)
        notifyNew(ctx, sp, "seenTitles", titles)
        return Result.success()
    }

    private fun notifyNew(ctx: Context, sp: SharedPreferences, key: String, items: List<Triple<String, String, String>>) {
        if (items.isEmpty()) return
        val old = sp.getString(key, null)?.split("\n")
        val seen = old?.toHashSet() ?: hashSetOf()
        val fresh = items.filter { it.first !in seen }
        sp.edit().putString(key, (fresh.map { it.first } + old.orEmpty()).take(1500).joinToString("\n")).apply()
        if (old == null) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, "android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) return
        val nm = NotificationManagerCompat.from(ctx)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("manga", "Update manga", NotificationManager.IMPORTANCE_DEFAULT))
        val tap = PendingIntent.getActivity(
            ctx, 77, Intent(ctx, MainActivity::class.java).putExtra("openManga", true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fresh.forEach { (id, title, text) ->
            nm.notify(id.hashCode(), NotificationCompat.Builder(ctx, "manga").setSmallIcon(R.drawable.ic_stat_lexiaa)
                .setContentTitle(title).setContentText(text).setContentIntent(tap).setAutoCancel(true).setGroup("manga").build())
        }
    }

    companion object {
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<MangaUpdateWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("manga-update", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
