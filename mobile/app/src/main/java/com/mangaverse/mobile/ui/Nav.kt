package com.mangaverse.mobile.ui

import android.net.Uri
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavHostController

/** Atalhos de navegação usados pelas telas. */
class Nav(val controller: NavHostController) {
    /** Animações que atravessam a troca de tela (desenhadas pelo [MotionHost]). */
    val flight = CoverFlight()
    val curtain = ChapterCurtain()
    val theme = ThemeSpread()

    fun manga(id: Long) = controller.navigate("manga/$id")
    /** Abre outro título no lugar do atual (ex.: depois de trocar a fonte): "voltar" não volta para o antigo. */
    fun replaceManga(id: Long) = controller.navigate("manga/$id") { popUpTo("manga/{id}") { inclusive = true } }
    fun sourceHunt(mangaId: Long) = controller.navigate("hunt/$mangaId")
    fun source(id: Long, listing: Listing = Listing.POPULAR, genre: Int = -1) =
        controller.navigate("source/$id?listing=${listing.name}&genre=$genre")
    fun extensions() = controller.navigate("extensions")
    fun settings() = controller.navigate("settings")
    fun guide() = controller.navigate("guide")
    fun search(query: String) = controller.navigate("search/${Uri.encode(query)}")
    /** Buscar um título em todas as extensões (inclusive as não instaladas). */
    fun extensionSearch(query: String = "") = controller.navigate("extsearch?q=${Uri.encode(query)}")
    fun read(chapterId: Long) = controller.navigate("read/$chapterId")
    fun downloads() = controller.navigate("downloads")
    fun webView(url: String, sourceId: Long) = controller.navigate("web/$sourceId?url=${Uri.encode(url)}")
    fun back() = controller.popBackStack()

    /** Pedido para a tela inicial mostrar uma aba (ex.: "LIBRARY", vindo de uma notificação). */
    val tabRequest = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Volta para a tela inicial na aba [tab]. */
    fun homeTab(tab: String) {
        controller.popBackStack("home", inclusive = false)
        tabRequest.value = tab
    }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav não fornecida") }
