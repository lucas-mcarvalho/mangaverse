package com.mangaverse.mobile

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.mangaverse.mobile.data.AdultFilter
import com.mangaverse.mobile.data.BackupManager
import com.mangaverse.mobile.data.CoverFetcher
import com.mangaverse.mobile.data.CoverKeyer
import com.mangaverse.mobile.data.Db
import com.mangaverse.mobile.data.DownloadManager
import com.mangaverse.mobile.data.PageFetcher
import com.mangaverse.mobile.data.PageKeyer
import com.mangaverse.mobile.data.SourceHunter
import com.mangaverse.mobile.ext.ExtensionManager
import com.mangaverse.mobile.notify.Notifications
import com.mangaverse.mobile.update.AppUpdater
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Path.Companion.toOkioPath
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.fullType
import java.io.File

/** O mesmo papel do `App` do Android: cria e guarda as partes do MangaVerse. [home]: pasta de dados do app. */
class App(val home: File) : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var network: NetworkHelper
    lateinit var db: Db
    lateinit var extensions: ExtensionManager
    lateinit var downloads: DownloadManager
    lateinit var updater: AppUpdater
    lateinit var notifications: Notifications
    lateinit var hunter: SourceHunter
    lateinit var adultFilter: AdultFilter
    lateinit var backup: BackupManager

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.mangaverse.mobile.ui.AppTheme.init(this)
        network = NetworkHelper(this)

        // O que as extensões pedem com Injekt.get<…>()
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        Injekt.addSingleton(fullType<Application>(), this)
        Injekt.addSingleton(fullType<Context>(), this)
        Injekt.addSingleton(fullType<NetworkHelper>(), network)
        Injekt.addSingleton(fullType<Json>(), json)
        Injekt.addSingleton(fullType<ProtoBuf>(), ProtoBuf)
        Injekt.addSingletonFactory(fullType<JavaScriptEngine>()) { JavaScriptEngine(this) }

        db = Db(this)
        extensions = ExtensionManager(this, network, scope)
        downloads = DownloadManager(this, extensions, scope)
        SingletonImageLoader.setSafe(::newImageLoader)
        extensions.init()
        backup = BackupManager(this)
        hunter = SourceHunter(this)
        adultFilter = AdultFilter(this)
        // caçada interrompida (app fechado no meio): remove as extensões que ela instalou só para testar
        scope.launch { runCatching { hunter.cleanupLeftovers() } }
        updater = AppUpdater(this, network, scope)
        notifications = Notifications(this)
    }

    /** Separado do [onCreate] para os testes não procurarem atualizações nem capítulos. */
    fun startBackground() {
        notifications.schedule()
        updater.checkOnStart()
    }

    private fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { network.client }))
                add(CoverFetcher.Factory(extensions, network))
                add(PageFetcher.Factory(extensions))
                add(CoverKeyer)
                add(PageKeyer)
            }
            .memoryCache { MemoryCache.Builder().maxSizeBytes(384L * 1024 * 1024).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images").toOkioPath()).maxSizeBytes(1024L * 1024 * 1024).build() }
            .crossfade(true)
            .build()

    companion object {
        lateinit var instance: App
            private set
    }
}

val Context.app: App get() = App.instance

/** Chaves de navegação que as telas compartilham com o app Android. */
object MainActivity {
    const val LAST_CHAPTER = "last_chapter"
}

object R {
    object drawable {
        const val nori = 1
    }
}
