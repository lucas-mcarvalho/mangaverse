package com.mangaverse.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.mangaverse.desktop.web.WebViewScreen
import com.mangaverse.mobile.MainActivity.LAST_CHAPTER
import com.mangaverse.mobile.app
import com.mangaverse.mobile.reader.ReaderScreen
import com.mangaverse.mobile.ui.*

enum class HomeTab(val label: String, val icon: ImageVector) {
    HOME("Início", Icons.Default.Home), SEARCH("Pesquisar", Icons.Default.Search), LIBRARY("Biblioteca", Icons.Default.LocalLibrary),
    HISTORY("Histórico", Icons.Default.History), BROWSE("Explorar", Icons.Default.Explore),
}

private var tab by mutableStateOf(HomeTab.HOME)

@Composable
fun currentRoute(controller: NavHostController): String? = controller.currentBackStackEntryAsState().value?.destination?.route

/** Barra lateral: as abas do celular, mais Downloads e Ajustes, à mão em qualquer tela menos no leitor. */
@Composable
fun SideBar(controller: NavHostController) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val route = currentRoute(controller)
    val installed by app.extensions.installed.collectAsState()
    val available by app.extensions.available.collectAsState()
    val updates = remember(installed, available) { app.extensions.updatesCount() }
    val queue by app.downloads.queue.collectAsState()
    Column(Modifier.width(92.dp).fillMaxHeight().background(Surface1).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HomeTab.entries.forEach { t ->
            SideItem(t.label, t.icon, route == "home" && tab == t, if (t == HomeTab.BROWSE) updates else 0) { nav.homeTab(t.name) }
        }
        Spacer(Modifier.weight(1f))
        SideItem("Downloads", Icons.Default.Download, route == "downloads", queue.size) { if (route != "downloads") nav.downloads() }
        SideItem("Ajustes", Icons.Default.Settings, route == "settings", 0) { if (route != "settings") nav.settings() }
    }
}

@Composable
private fun SideItem(label: String, icon: ImageVector, selected: Boolean, badge: Int, onClick: () -> Unit) {
    val color = if (selected) AccentLight else Muted
    Column(
        Modifier.padding(horizontal = 8.dp, vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) Surface2 else Color.Transparent).clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) { Icon(icon, null, tint = color) }
        Spacer(Modifier.height(4.dp))
        Text(label, color = color, fontSize = 11.sp, maxLines = 1, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun Home() {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val states = rememberSaveableStateHolder()
    val request by nav.tabRequest.collectAsState()
    LaunchedEffect(request) { request?.let { name -> HomeTab.entries.firstOrNull { it.name == name }?.let { tab = it }; nav.tabRequest.value = null } }
    val installed by app.extensions.installed.collectAsState()
    val available by app.extensions.available.collectAsState()
    val updates = remember(installed, available) { app.extensions.updatesCount() }
    val queue by app.downloads.queue.collectAsState()
    AnimatedContent(tab, Modifier.fillMaxSize(), transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) }, label = "Troca de aba") { t ->
        states.SaveableStateProvider(t.name) {
            when (t) {
                HomeTab.HOME -> CatalogHomeTab(openSearch = { tab = HomeTab.SEARCH }, goToExtensions = { nav.extensions() })
                HomeTab.SEARCH -> GlobalSearchScreen("", inTab = true, goToExtensions = { nav.extensions() })
                HomeTab.LIBRARY -> LibraryTab(queue.size)
                HomeTab.HISTORY -> HistoryTab()
                HomeTab.BROWSE -> BrowseTab(updates)
            }
        }
    }
}

@Composable
fun DesktopNavHost(controller: NavHostController, modifier: Modifier) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val long = { name: String -> navArgument(name) { type = NavType.LongType } }
    Box(modifier) {
        NavHost(
            controller, startDestination = "home", modifier = Modifier.fillMaxSize(),
            enterTransition = { fadeIn(tween(170)) }, exitTransition = { fadeOut(tween(110)) },
            popEnterTransition = { fadeIn(tween(150)) }, popExitTransition = { fadeOut(tween(110)) },
        ) {
            composable("home") { Home() }
            composable("manga/{id}", listOf(long("id"))) { MangaScreen(it.savedStateHandle.get<Long>("id")!!, it.savedStateHandle) }
            composable("hunt/{id}", listOf(long("id"))) { SourceHuntScreen(it.savedStateHandle.get<Long>("id")!!) }
            composable(
                "source/{id}?listing={listing}&genre={genre}",
                listOf(
                    long("id"),
                    navArgument("listing") { type = NavType.StringType; defaultValue = Listing.POPULAR.name },
                    navArgument("genre") { type = NavType.IntType; defaultValue = -1 },
                ),
            ) {
                val args = it.savedStateHandle
                val listing = runCatching { Listing.valueOf(args.get<String>("listing").orEmpty()) }.getOrDefault(Listing.POPULAR)
                SourceScreen(args.get<Long>("id")!!, listing, args.get<Int>("genre") ?: -1)
            }
            composable("extensions") { ExtensionsTab(onBack = { controller.popBackStack() }) }
            composable("settings") { SettingsScreen() }
            composable("guide") { GuideScreen(onDone = { GuidePrefs.markSeen(app); controller.popBackStack() }) }
            composable("search/{q}", listOf(navArgument("q") { type = NavType.StringType })) { GlobalSearchScreen(it.savedStateHandle.get<String>("q").orEmpty()) }
            composable("downloads") { DownloadsScreen() }
            composable("extsearch?q={q}", listOf(navArgument("q") { type = NavType.StringType; defaultValue = "" })) {
                ExtensionSearchScreen(it.savedStateHandle.get<String>("q").orEmpty())
            }
            composable("web/{source}?url={url}", listOf(long("source"), navArgument("url") { type = NavType.StringType; defaultValue = "" })) {
                WebViewScreen(it.savedStateHandle.get<String>("url").orEmpty(), it.savedStateHandle.get<Long>("source")!!)
            }
            composable("read/{id}", listOf(long("id"))) { e ->
                val id = e.savedStateHandle.get<Long>("id")!!
                // ao sair, a página do título volta para este capítulo (vale também se trocou de capítulo lendo)
                LaunchedEffect(e) { controller.previousBackStackEntry?.savedStateHandle?.set(LAST_CHAPTER, id) }
                ReaderScreen(
                    id, onBack = { controller.popBackStack() },
                    openChapter = { c -> controller.navigate("read/$c") { popUpTo("read/{id}") { inclusive = true } } },
                    onChapterShown = { c -> controller.previousBackStackEntry?.savedStateHandle?.set(LAST_CHAPTER, c) },
                )
            }
        }
        UpdatePrompt()
        // primeira abertura: boas-vindas (com a opção de trazer a biblioteca do celular) e o guia
        var welcome by rememberSaveable { mutableStateOf(GuidePrefs.takeFirstOpen(app)) }
        val restore = rememberRestoreBackup()
        if (welcome) WelcomeBackDialog(onRestore = restore, onStartFresh = { welcome = false; nav.guide() })
        var news by remember { mutableStateOf(WhatsNew.pending(app)) }
        if (!welcome && news.isNotEmpty()) WhatsNewDialog(news) { WhatsNew.markSeen(app); news = emptyList() }
    }
}
