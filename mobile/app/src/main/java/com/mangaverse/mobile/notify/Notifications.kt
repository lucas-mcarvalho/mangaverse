package com.mangaverse.mobile.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.mangaverse.mobile.MainActivity
import com.mangaverse.mobile.R
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.CoverModel
import com.mangaverse.mobile.data.NewChapters
import com.mangaverse.mobile.data.updateLibrary
import com.mangaverse.mobile.update.AppRelease
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Avisos do sistema: capítulos novos dos títulos da biblioteca (favoritos) e versão nova do app. Um trabalho periódico
 * ([BackgroundCheckWorker]) faz as duas verificações mesmo com o app fechado.
 */
class Notifications(private val context: Context) {

    data class Settings(val chapters: Boolean, val appUpdates: Boolean, val intervalHours: Int)

    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(
        Settings(prefs.getBoolean("chapters", true), prefs.getBoolean("app_updates", true), prefs.getInt("interval_hours", 6)),
    )
    val settings: StateFlow<Settings> = _settings

    fun updateSettings(s: Settings) {
        prefs.edit().putBoolean("chapters", s.chapters).putBoolean("app_updates", s.appUpdates).putInt("interval_hours", s.intervalHours).apply()
        val reschedule = s.intervalHours != _settings.value.intervalHours || (s.chapters || s.appUpdates) != (_settings.value.chapters || _settings.value.appUpdates)
        _settings.value = s
        if (reschedule) schedule(replace = true)
    }

    /** Se o app já pediu a permissão de notificações (Android 13+) — pede só uma vez sozinho. */
    var askedPermission: Boolean
        get() = prefs.getBoolean("asked_permission", false)
        set(v) = prefs.edit().putBoolean("asked_permission", v).apply()

    /** Se o botão dos Ajustes já pediu a permissão de novo (depois disso, abre os ajustes do Android). */
    var askedPermissionTwice: Boolean
        get() = prefs.getBoolean("asked_permission_twice", false)
        set(v) = prefs.edit().putBoolean("asked_permission_twice", v).apply()

    fun canNotify(): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_CHAPTERS, "Capítulos novos", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Quando sai capítulo novo de um título da sua biblioteca"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, "Atualizações do app", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Quando há uma versão nova do MangaVerse"
            },
        )
    }

    /** Agenda a verificação periódica (ou cancela, se os dois avisos estiverem desligados). */
    fun schedule(replace: Boolean = false) {
        val wm = WorkManager.getInstance(context)
        val s = _settings.value
        if (!s.chapters && !s.appUpdates) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackgroundCheckWorker>(s.intervalHours.toLong(), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(s.intervalHours.toLong(), TimeUnit.HOURS)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Uma notificação por título com capítulo novo, agrupadas. */
    suspend fun notifyNewChapters(news: List<NewChapters>) {
        if (news.isEmpty() || !canNotify()) return
        val nm = NotificationManagerCompat.from(context)
        news.forEach { n ->
            val latest = n.chapters.first()
            val text = if (n.chapters.size == 1) latest.name else "${n.chapters.size} capítulos novos · último: ${latest.name}"
            val builder = NotificationCompat.Builder(context, CHANNEL_CHAPTERS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(n.manga.title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(n.chapters.take(5).joinToString("\n") { it.name }))
                .setContentIntent(openIntent(MainActivity.EXTRA_MANGA, n.manga.id, n.manga.id.toInt()))
                .setAutoCancel(true)
                .setGroup(GROUP_CHAPTERS)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            cover(n.manga.source, n.manga.thumbnailUrl)?.let { builder.setLargeIcon(it) }
            post(nm, NOTIF_CHAPTERS_BASE + (n.manga.id % 100_000).toInt(), builder)
        }
        if (news.size > 1) {
            val total = news.sumOf { it.chapters.size }
            val summary = NotificationCompat.Builder(context, CHANNEL_CHAPTERS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("$total capítulo(s) novo(s)")
                .setContentText(news.joinToString { it.manga.title })
                .setStyle(NotificationCompat.InboxStyle().also { st -> news.take(6).forEach { st.addLine("${it.manga.title}: ${it.chapters.first().name}") } })
                .setContentIntent(openIntent(MainActivity.EXTRA_LIBRARY, 1, NOTIF_CHAPTERS_SUMMARY))
                .setAutoCancel(true)
                .setGroup(GROUP_CHAPTERS)
                .setGroupSummary(true)
            post(nm, NOTIF_CHAPTERS_SUMMARY, summary)
        }
    }

    /** Avisa de uma versão nova (só uma vez por versão). */
    fun notifyAppUpdate(release: AppRelease) {
        if (!canNotify() || prefs.getString("notified_version", null) == release.version) return
        val builder = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("MangaVerse ${release.version} disponível")
            .setContentText("Toque para atualizar o app")
            .also { b -> if (release.notes.isNotBlank()) b.setStyle(NotificationCompat.BigTextStyle().bigText("Toque para atualizar o app.\n\n${release.notes}")) }
            .setContentIntent(openIntent(MainActivity.EXTRA_UPDATE, 1, NOTIF_UPDATE))
            .setAutoCancel(true)
        if (post(NotificationManagerCompat.from(context), NOTIF_UPDATE, builder)) prefs.edit().putString("notified_version", release.version).apply()
    }

    private fun post(nm: NotificationManagerCompat, id: Int, builder: NotificationCompat.Builder): Boolean = try {
        nm.notify(id, builder.build())
        true
    } catch (e: SecurityException) {
        Log.w(TAG, "Sem permissão para notificar", e)
        false
    }

    private fun openIntent(extra: String, value: Long, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(extra, value)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Capa do título para a notificação (pelo mesmo carregador de imagens do app, com cache). */
    private suspend fun cover(sourceId: Long, url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return withTimeoutOrNull(15_000) {
            runCatching {
                val request = ImageRequest.Builder(context).data(CoverModel(sourceId, url)).size(256).allowHardware(false).build()
                SingletonImageLoader.get(context).execute(request).image?.toBitmap()
            }.getOrNull()
        }
    }

    companion object {
        private const val TAG = "Notifications"
        const val CHANNEL_CHAPTERS = "chapters"
        const val CHANNEL_UPDATES = "app_updates"
        private const val GROUP_CHAPTERS = "com.mangaverse.mobile.CHAPTERS"
        private const val WORK_NAME = "background-check"
        private const val NOTIF_UPDATE = 1
        private const val NOTIF_CHAPTERS_SUMMARY = 2
        private const val NOTIF_CHAPTERS_BASE = 1000
        val INTERVALS = listOf(3, 6, 12, 24)
    }
}

/** Verificação periódica: capítulos novos da biblioteca e versão nova do app. */
class BackgroundCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val settings = app.notifications.settings.value
        if (settings.appUpdates) {
            runCatching {
                val release = app.updater.check(manual = false)
                if (release != null && release.version != app.updater.skippedVersion) app.notifications.notifyAppUpdate(release)
            }.onFailure { Log.w("BackgroundCheck", "Falha ao procurar versão nova", it) }
        }
        if (settings.chapters) {
            // as extensões carregam junto com o app; espera até 1 min por elas
            withTimeoutOrNull(60_000) { app.extensions.ready.first { it } } ?: return Result.retry()
            val result = runCatching { updateLibrary(app) }.getOrElse {
                Log.w("BackgroundCheck", "Falha ao atualizar a biblioteca", it)
                return Result.retry()
            }
            app.notifications.notifyNewChapters(result.news)
        }
        return Result.success()
    }
}
