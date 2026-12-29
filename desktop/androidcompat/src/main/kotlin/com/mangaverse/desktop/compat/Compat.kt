package com.mangaverse.desktop.compat

import android.webkit.WebView
import org.koin.core.context.startKoin
import xyz.nulldev.androidcompat.androidCompatModule
import xyz.nulldev.androidcompat.androidimpl.CustomContext
import xyz.nulldev.androidcompat.config.ApplicationInfoConfigModule
import xyz.nulldev.androidcompat.config.FilesConfigModule
import xyz.nulldev.androidcompat.config.SystemConfigModule
import xyz.nulldev.ts.config.CONFIG_PREFIX
import xyz.nulldev.ts.config.GlobalConfigManager
import xyz.nulldev.ts.config.configManagerModule
import java.io.File
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy

/** Sobe o "Android de mentira" em que as extensões rodam, com todos os arquivos dentro de [dataDir]. */
object Compat {
    lateinit var context: CustomContext
        private set
    lateinit var cookies: PersistentCookieStore
        private set

    fun start(dataDir: File, userAgent: String) {
        dataDir.mkdirs()
        // precisa vir antes de qualquer classe do AndroidCompat
        System.setProperty("$CONFIG_PREFIX.server.rootDir", dataDir.absolutePath)
        System.setProperty("http.agent", userAgent)
        // o GraalJS roda no Java comum, só mais devagar: não precisa do aviso
        System.setProperty("polyglot.engine.WarnInterpreterOnly", "false")

        cookies = PersistentCookieStore(File(dataDir, "cookies.json"))
        CookieHandler.setDefault(CookieManager(cookies, CookiePolicy.ACCEPT_ALL))

        GlobalConfigManager.registerModules(
            FilesConfigModule.register(GlobalConfigManager.config),
            ApplicationInfoConfigModule.register(GlobalConfigManager.config),
            SystemConfigModule.register(GlobalConfigManager.config),
        )
        WebView.setProviderFactory { _: WebView -> throw UnsupportedOperationException("Esta fonte precisa de um navegador embutido, que a versão para PC não tem.") }

        val koin = startKoin { modules(androidCompatModule(), configManagerModule()) }.koin
        context = koin.get()
        // se algo leu a configuração antes da hora, os arquivos iriam para outra pasta sem ninguém perceber
        check(context.filesDir.canonicalFile.startsWith(dataDir.canonicalFile)) { "Pasta de dados errada: ${context.filesDir}" }
    }
}
