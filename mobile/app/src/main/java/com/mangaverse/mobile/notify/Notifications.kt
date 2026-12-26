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
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.mangaverse.mobile.MainActivity
import com.mangaverse.mobile.R
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.BackupManager
import com.mangaverse.mobile.data.CoverModel
import com.mangaverse.mobile.data.LibraryUpdateResult
import com.mangaverse.mobile.data.NewChapters
import com.mangaverse.mobile.data.updateLibrary
import com.mangaverse.mobile.update.AppRelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    // fora do backup: num aparelho novo ou depois de reinstalar, a permissão precisa ser pedida de novo
    private val device = context.getSharedPreferences(BackupManager.DEVICE_PREFS, Context.MODE_PRIVATE)

    /** Se o app já pediu a permissão de notificações (Android 13+) — pede só uma vez sozinho. */
    var askedPermission: Boolean
        get() = device.getBoolean("asked_permission", false)
        set(v) = device.edit().putBoolean("asked_permission", v).apply()

    /** Se o botão dos Ajustes já pediu a permissão de novo (depois disso, abre os ajustes do Android). */
    var askedPermissionTwice: Boolean
        get() = device.getBoolean("asked_permission_twice", false)
        set(v) = device.edit().putBoolean("asked_permission_twice", v).apply()

    /** Última varredura da biblioteca, mostrada nos Ajustes. */
    data class LastCheck(val at: Long, val summary: String)

    private val _lastCheck = MutableStateFlow(LastCheck(prefs.getLong("last_check", 0), prefs.getString("last_result", "").orEmpty()))
    val lastCheck: StateFlow<LastCheck> = _lastCheck

    fun recordCheck(r: LibraryUpdateResult) {
        if (r.checked == 0) return // biblioteca vazia (ex.: antes de recuperar um backup): não conta como procura feita
        val summary = buildString {
            append("${r.checked} título(s) conferido(s), ")
            append(if (r.newChapters == 0) "nenhum capítulo novo" else "${r.newChapters} capítulo(s) novo(s)")
            if (r.failures.isNotEmpty()) append(". ${r.failures.size} falha(s): ${r.failures.first()}")
        }
        val now = System.currentTimeMillis()
        prefs.edit().putLong("last_check", now).putString("last_result", summary).apply()
        _lastCheck.value = LastCheck(now, summary)
    }

    fun canNotify(): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Como [canNotify], mas confere também se a categoria "Capítulos novos" não foi desligada no Android. */
    fun canNotifyChapters(): Boolean = canNotify() &&
        NotificationManagerCompat.from(context).getNotificationChannel(CHANNEL_CHAPTERS)?.importance != NotificationManager.IMPORTANCE_NONE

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

    /**
     * Procura capítulos novos já, sem esperar o horário: ao abrir o app, se passou do intervalo (há celulares que
     * impedem o trabalho em segundo plano), ou quando a pessoa pede nos Ajustes ([force]).
     */
    fun checkNow(force: Boolean) {
        val s = _settings.value
        if (!force && (!s.chapters || System.currentTimeMillis() - _lastCheck.value.at < TimeUnit.HOURS.toMillis(s.intervalHours.toLong()))) return
        val request = OneTimeWorkRequestBuilder<BackgroundCheckWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(KEY_FORCE to true))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP, request)
    }

    /** Se há uma procura pedida por [checkNow] em andamento. */
    val checking: Flow<Boolean> get() = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK_NOW).map { l -> l.any { !it.state.isFinished } }

    private val notifyLock = Mutex()

    /**
     * Avisa os capítulos novos que estão marcados no banco. Cada título só é desmarcado depois que o aviso dele saiu: se o
     * Android encerrar o app no meio da varredura, ou a permissão estiver bloqueada, o aviso sai na próxima vez.
     */
    suspend fun notifyPending() {
        if (!_settings.value.chapters || !canNotifyChapters()) return
        notifyLock.withLock {
            val hidden = context.app.extensions.hiddenSourceIds()
            notifyNewChapters(context.app.db.pendingNews().filter { it.manga.source !in hidden })
        }
    }

    /** A pessoa abriu a página do título: não precisa mais avisar. */
    suspend fun seen(mangaId: Long) {
        context.app.db.clearNews(mangaId)
        NotificationManagerCompat.from(context).cancel(chapterNotificationId(mangaId))
    }

    private fun chapterNotificationId(mangaId: Long) = NOTIF_CHAPTERS_BASE + (mangaId % 100_000).toInt()

    /** Uma notificação por título com capítulo novo, agrupadas. */
    private suspend fun notifyNewChapters(news: List<NewChapters>) {
        if (news.isEmpty()) return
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
            if (post(nm, chapterNotificationId(n.manga.id), builder)) context.app.db.clearNews(n.manga.id)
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
        private const val WORK_NOW = "background-check-now"
        const val KEY_FORCE = "force"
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
            // o que sobrou de uma varredura interrompida
            app.notifications.notifyPending()
            // a verificação feita há pouco (pelo app aberto ou à mão) já vale por esta
            val recent = System.currentTimeMillis() - app.notifications.lastCheck.value.at < TimeUnit.MINUTES.toMillis(30)
            if (recent && !inputData.getBoolean(Notifications.KEY_FORCE, false)) return Result.success()
            try {
                updateLibrary(app)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("BackgroundCheck", "Falha ao atualizar a biblioteca", e)
                return Result.retry()
            }
            app.notifications.notifyPending()
        }
        return Result.success()
    }
}
