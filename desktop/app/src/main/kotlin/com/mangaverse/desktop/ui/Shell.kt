package com.mangaverse.desktop.ui

import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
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
    val selected = when (route) { "home" -> tab.ordinal; "downloads" -> HomeTab.entries.size; "settings" -> HomeTab.entries.size + 1; else -> -1 }
    // fora das abas (página de um título, extensões…) o marcador some onde estava e volta de lá
    var last by remember { mutableIntStateOf(selected.coerceAtLeast(0)) }
    if (selected >= 0) last = selected
    val active = rememberStretch(last)
    val shown = animateFloatAsState(if (selected >= 0) 1f else 0f, Motion.fade(Motion.TAP), label = "Aba ativa")
    val spots = remember { mutableStateMapOf<Int, Rect>() }
    val fill = Surface2
    val mark = AccentLight
    val opening = LocalOpening.current
    BoxWithConstraints(Modifier.width(92.dp).fillMaxHeight().background(Surface1)) {
    // janela baixa: os itens se apertam para caberem todos
    val tight = maxHeight < 660.dp
    Column(
        Modifier.fillMaxSize().padding(vertical = if (tight) 6.dp else 14.dp).enters(opening, last + 1, Motion.BLOCK_STAGGER).drawBehind {
            // posição entre dois itens: as abas e os dois de baixo têm distâncias diferentes
            fun at(v: Float, edge: (Rect) -> Float): Float? {
                val i = v.coerceIn(0f, HomeTab.entries.size + 1f)
                val a = spots[i.toInt()] ?: return null
                val b = spots[kotlin.math.ceil(i).toInt()] ?: a
                return edge(a) + (edge(b) - edge(a)) * (i - i.toInt())
            }
            val top = at(active.start.value) { it.top } ?: return@drawBehind
            val bottom = at(active.end.value) { it.bottom } ?: return@drawBehind
            val side = 8.dp.toPx()
            drawRoundRect(fill, Offset(side, top), Size(size.width - 2 * side, (bottom - top).coerceAtLeast(0f)), CornerRadius(12.dp.toPx()), alpha = shown.value)
            drawRoundRect(mark, Offset(0f, top + 14.dp.toPx()), Size(3.dp.toPx(), (bottom - top - 28.dp.toPx()).coerceAtLeast(0f)), CornerRadius(2.dp.toPx()), alpha = shown.value)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SideBook()
        Spacer(Modifier.height(if (tight) 4.dp else 12.dp))
        fun spot(i: Int) = Modifier.onPlaced { spots[i] = Rect(it.positionInParent(), it.size.toSize()) }
        @Composable
        fun item(i: Int, label: String, icon: ImageVector, badge: Int, onClick: () -> Unit) =
            SideItem(label, icon, selected == i, badge, tight, spot(i).enters(opening, i, Motion.BLOCK_STAGGER, dx = (-72).dp), onClick)
        HomeTab.entries.forEach { t ->
            item(t.ordinal, t.label, t.icon, if (t == HomeTab.BROWSE) updates else 0) { nav.homeTab(t.name) }
        }
        Spacer(Modifier.weight(1f))
        item(HomeTab.entries.size, "Downloads", Icons.Default.Download, queue.size) { if (route != "downloads") nav.downloads() }
        item(HomeTab.entries.size + 1, "Ajustes", Icons.Default.Settings, 0) { if (route != "settings") nav.settings() }
    }
    }
}

@Composable
private fun SideItem(label: String, icon: ImageVector, selected: Boolean, badge: Int, tight: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color by animateColorAsState(if (selected) AccentLight else Muted, Motion.fade(Motion.TAP), label = "Aba")
    val lift = animateFloatAsState(if (selected) 1f else 0f, Motion.TabFront(), label = "Ícone")
    Column(
        Modifier.padding(horizontal = 8.dp, vertical = if (tight) 1.dp else 3.dp).then(modifier).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(vertical = if (tight) 3.dp else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.graphicsLayer { translationY = -lift.value * 3.dp.toPx() }) { BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) { Icon(icon, null, tint = color) } }
        Spacer(Modifier.height(if (tight) 1.dp else 4.dp))
        Text(label, color = color, fontSize = 11.sp, lineHeight = if (tight) 14.sp else TextUnit.Unspecified, maxLines = 1, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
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
    AnimatedContent(
        tab, Modifier.fillMaxSize(), label = "Troca de aba",
        transitionSpec = {
            // as abas ficam uma embaixo da outra: a tela nova vem do mesmo lado
            val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
            (fadeIn(Motion.fade(Motion.SCREEN)) + slideInVertically(Motion.ease(Motion.SCREEN)) { direction * it / 18 }) togetherWith
                (fadeOut(Motion.fade()) + slideOutVertically(Motion.ease(Motion.SCREEN)) { -direction * it / 24 })
        },
    ) { t ->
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
            enterTransition = { fadeIn(Motion.fade(Motion.SCREEN)) + slideInHorizontally(Motion.ease(Motion.SCREEN)) { it / 20 } },
            exitTransition = { fadeOut(Motion.fade()) },
            popEnterTransition = { fadeIn(Motion.fade(Motion.SCREEN)) },
            popExitTransition = { fadeOut(Motion.fade()) + slideOutHorizontally(Motion.ease(Motion.SCREEN)) { it / 20 } },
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
        // primeira abertura: boas-vindas (com a opção de trazer a biblioteca do celular) e o guia
        var welcome by rememberSaveable { mutableStateOf(GuidePrefs.takeFirstOpen(app)) }
        var news by remember { mutableStateOf(WhatsNew.pending(app)) }
        val opening = LocalOpening.current
        val notice = nextNotice(opening.done, welcome, currentRoute(controller) == "guide", news.isNotEmpty())
        val restore = rememberRestoreBackup()
        if (notice == Notice.WELCOME) WelcomeBackDialog(onRestore = restore, onStartFresh = { nav.guide(); welcome = false })
        if (notice == Notice.NEWS) WhatsNewDialog(news) { WhatsNew.markSeen(app); news = emptyList() }
        if (notice == Notice.UPDATE) UpdatePrompt()
        OfflineNotice(opening, quiet = notice != Notice.UPDATE)
    }
}
