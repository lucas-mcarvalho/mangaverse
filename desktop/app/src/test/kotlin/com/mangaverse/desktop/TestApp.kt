package com.mangaverse.desktop

import com.mangaverse.mobile.App
import com.mangaverse.mobile.ext.ExtensionManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** O app sem janela, numa pasta de dados só dos testes. O ambiente das extensões só pode subir uma vez por processo. */
object TestApp {
    val app: App by lazy {
        Paths.data.deleteRecursively()
        startApp(Paths.data).also { a -> runBlocking { a.extensions.ready.first { it } } }
    }
    val extensions: ExtensionManager get() = app.extensions
}
