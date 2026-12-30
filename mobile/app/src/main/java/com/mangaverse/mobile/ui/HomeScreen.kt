package com.mangaverse.mobile.ui

import com.mangaverse.mobile.App
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Add
import com.mangaverse.mobile.data.readingOrder
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.HistoryItem
import com.mangaverse.mobile.data.LibraryManga
import com.mangaverse.mobile.data.updateLibrary
import com.mangaverse.mobile.ext.ExtensionManager
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private enum class Tab(val label: String) { HOME("Início"), SEARCH("Pesquisar"), LIBRARY("Biblioteca"), HISTORY("Histórico"), BROWSE("Explorar") }

@Composable
fun HomeScreen() {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val tabState = rememberSaveableStateHolder()
    val tabRequest by nav.tabRequest.collectAsState()
    androidx.compose.runtime.LaunchedEffect(tabRequest) {
        tabRequest?.let { name -> Tab.entries.firstOrNull { it.name == name }?.let { tab = it }; nav.tabRequest.value = null }
    }
    val installed by app.extensions.installed.collectAsState()
    val available by app.extensions.available.collectAsState()
    val updates = remember(installed, available) { app.extensions.updatesCount() }
    val queue by app.downloads.queue.collectAsState()

    Scaffold(
        bottomBar = {
            val active = rememberStretch(tab.ordinal)
            NavigationBar(
                containerColor = Surface1, tonalElevation = 0.dp,
                modifier = Modifier.drawWithContent {
                    drawContent()
                    val step = size.width / Tab.entries.size
                    val y = 2.dp.toPx()
                    drawLine(AccentLight, Offset(step * (active.start.value + .5f) - 14.dp.toPx(), y), Offset(step * (active.end.value + .5f) + 14.dp.toPx(), y), 3.dp.toPx())
                },
            ) {
                Tab.entries.forEach { t ->
                    val lift by animateFloatAsState(if (t == tab) 1f else 0f, Motion.TabFront(), label = "Ícone")
                    NavigationBarItem(
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AccentLight, selectedTextColor = AccentLight,
                            unselectedIconColor = Muted, unselectedTextColor = Muted, indicatorColor = Color.Transparent,
                        ),
                        selected = tab == t, onClick = { tab = t }, label = { Text(t.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (t == tab) FontWeight.Bold else FontWeight.Medium) },
                        icon = {
                            BadgedBox(badge = { if (t == Tab.BROWSE && updates > 0) Badge { Text("$updates") } }) {
                                Icon(
                                    when (t) {
                                        Tab.HOME -> Icons.Default.Home
                                        Tab.SEARCH -> Icons.Default.Search
                                        Tab.LIBRARY -> Icons.Default.LocalLibrary
                                        Tab.HISTORY -> Icons.Default.History
                                        Tab.BROWSE -> Icons.Default.Explore
                                    },
                                    null, Modifier.graphicsLayer {
                                        translationY = -lift * 3.dp.toPx()
                                        scaleX = 1f + lift * .1f
                                        scaleY = scaleX
                                    },
                                )
                            }
                        },
                    )
                }
            }
        },
    ) { pad ->
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.padding(bottom = pad.calculateBottomPadding()).fillMaxSize(),
            transitionSpec = {
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (fadeIn(Motion.fade(Motion.SCREEN)) + slideInHorizontally(Motion.ease(Motion.SCREEN)) { direction * it / 10 }) togetherWith
                    (fadeOut(Motion.fade()) + slideOutHorizontally(Motion.ease(Motion.SCREEN)) { -direction * it / 14 })
            },
            label = "Troca de aba",
        ) { visibleTab ->
            // cada aba guarda o próprio estado (texto da pesquisa, rolagem…) ao trocar de aba
            tabState.SaveableStateProvider(visibleTab.name) {
                when (visibleTab) {
                    Tab.HOME -> CatalogHomeTab(openSearch = { tab = Tab.SEARCH }, goToExtensions = { nav.extensions() })
                    Tab.SEARCH -> GlobalSearchScreen("", inTab = true, goToExtensions = { nav.extensions() })
                    Tab.LIBRARY -> LibraryTab(queue.size)
                    Tab.HISTORY -> HistoryTab()
                    Tab.BROWSE -> BrowseTab(updates)
                }
            }
        }
    }
}

@Composable
fun DownloadsAction(count: Int) {
    val nav = LocalNav.current
    IconButton({ nav.downloads() }) {
        BadgedBox(badge = { if (count > 0) Badge { Text("$count") } }) { Icon(Icons.Default.Download, "Downloads") }
    }
}

private enum class LibrarySort(val label: String) { TITLE("A–Z"), LAST_READ("Lidos recentemente"), UNREAD("Não lidos"), ADDED("Adicionados") }

@Composable
private fun LibraryTab(queueSize: Int) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val installed by app.extensions.installed.collectAsState()
    val settings by app.extensions.settings.collectAsState()
    // com o modo +18 desligado, títulos de fontes +18 não aparecem
    val hidden = remember(installed, settings) { app.extensions.hiddenSourceIds() }
    val items = rememberQuery(hidden) { app.db.library().filter { it.manga.source !in hidden } }
    var filter by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.LAST_READ) }
    var updating by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    val prefs = remember { CatalogPrefs(app) }
    var asList by remember { mutableStateOf(prefs.libraryAsList) }
    val shift = remember { CoverShift() }
    // a grade e a lista têm cada uma a sua rolagem; a troca começa no mesmo título
    val top = remember { intArrayOf(0) }
    val grid = rememberSaveable(asList, saver = LazyGridState.Saver) { LazyGridState(top[0]) }
    var switching by remember { mutableStateOf(false) }
    LaunchedEffect(asList) {
        if (!switching) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        shift.settle()
        switching = false
    }
    fun toggleLayout() {
        shift.capture()
        top[0] = grid.firstVisibleItemIndex
        switching = true
        asList = !asList
        prefs.libraryAsList = asList
    }

    fun update() {
        if (updating) return
        updating = true
        progress = 0f
        scope.launch {
            val r = updateLibrary(app) { done, total -> progress = done.toFloat() / total.coerceAtLeast(1) }
            updating = false
            // também vira notificação: diz quais títulos têm capítulo novo
            if (r.newChapters > 0) app.scope.launch { app.notifications.notifyPending() }
            val msg = buildString {
                append(if (r.newChapters == 0) "Nenhum capítulo novo" else "${r.newChapters} capítulo(s) novo(s) em ${r.updated} título(s)")
                if (r.failures.isNotEmpty()) append(" · ${r.failures.size} falha(s): ${r.failures.first()}")
            }
            snackbar.showSnackbar(msg)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        OutlinedTextField(
                            filter, { filter = it }, singleLine = true, placeholder = { Text("Filtrar biblioteca") },
                            modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                        )
                    } else {
                        Text("Biblioteca", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton({ searching = !searching; if (!searching) filter = "" }) {
                        Icon(if (searching) Icons.Default.Close else Icons.Default.Search, "Filtrar")
                    }
                    IconButton(::toggleLayout) { Icon(if (asList) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList, if (asList) "Ver em grade" else "Ver em lista") }
                    IconButton(::update, enabled = !updating) { Icon(Icons.Default.Refresh, "Procurar capítulos novos") }
                    DownloadsAction(queueSize)
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (updating) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(), color = AccentLight)
            val list = items
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState(
                    "Sua biblioteca está vazia",
                    "Procure títulos no Início ou na Pesquisa e toque em “Adicionar à biblioteca”.",
                )
                else -> {
                    ChapterAlertsBlocked()
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LibrarySort.entries.forEach { s -> Pill(s.label, sort == s) { sort = s } }
                    }
                    val shown = remember(list, filter, sort) { sortLibrary(list, filter, sort) }
                    val card = @Composable { item: LibraryManga, shifted: Shifted ->
                        val subtitle = if (item.total == 0) "Sem capítulos" else "${item.read}/${item.total} lidos"
                        val read = if (item.total > 0) item.read.toFloat() / item.total else null
                        val badge = item.unread.takeIf { it > 0 }?.toString()
                        val onContinue: (() -> Unit)? = if (item.unread > 0) ({ scope.launch { continueReading(app, nav, item.manga.id) } }) else null
                        if (asList) TitleLine(item.manga.title, item.manga.source, item.manga.thumbnailUrl, subtitle, read, badge, shifted.cover, shifted.rest, onContinue) { nav.manga(item.manga.id) }
                        else TitleCard(
                            item.manga.title, item.manga.source, item.manga.thumbnailUrl, subtitle, read, badge,
                            coverModifier = shifted.cover, textAlpha = shifted.rest, onContinue = onContinue,
                        ) { nav.manga(item.manga.id) }
                    }
                    Box(Modifier.fillMaxSize()) {
                        if (shown.isEmpty()) {
                            EmptyState("Nenhum título encontrado", "Tente outro título ou procure pelo nome do autor.") {
                                TextButton({ filter = "" }) { Text("Limpar filtro") }
                            }
                        } else NoriRefresh(updating, ::update, Modifier.fillMaxSize()) {
                            key(asList) {
                                LazyVerticalGrid(
                                    if (asList) GridCells.Adaptive(330.dp) else GridCells.Adaptive(108.dp), Modifier.fillMaxSize(), state = grid, contentPadding = PaddingValues(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    itemsIndexed(shown, key = { _, it -> it.manga.id }) { i, item ->
                                        // quem sai encolhe por conta própria (LeavingItems)
                                        Box(Modifier.animateItem(Motion.fade(Motion.EXIT), Motion.Reorder(), null)) {
                                            card(item, rememberShifted(shift, item.manga.id, i - top[0], switching))
                                        }
                                    }
                                }
                            }
                        }
                        val still = remember { Shifted(Modifier) { 1f } }
                        LeavingItems(shown, { it.manga.id }, grid) { card(it, still) }
                    }
                }
            }
        }
    }
}

/** Abre o leitor de onde a pessoa parou no título. */
internal suspend fun continueReading(app: App, nav: Nav, mangaId: Long) {
    val next = resumeChapter(readingOrder(app.db.chapters(mangaId)))
    if (next != null) nav.read(next.id) else nav.manga(mangaId)
}

/** Aviso na biblioteca quando o Android está barrando as notificações de capítulo novo. */
@Composable
private fun ChapterAlertsBlocked() {
    val notifications = LocalContext.current.app.notifications
    val nav = LocalNav.current
    val settings by notifications.settings.collectAsState()
    var allowed by remember { mutableStateOf(notifications.canNotifyChapters()) }
    LifecycleResumeEffect(Unit) {
        allowed = notifications.canNotifyChapters()
        onPauseOrDispose { }
    }
    if (allowed || !settings.chapters) return
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface2)
            .clickable { nav.settings() }.padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("As notificações estão bloqueadas: você não é avisado dos capítulos novos.", fontSize = 13.sp, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        TextButton({ nav.settings() }) { Text("Resolver") }
    }
}

private fun sortLibrary(list: List<LibraryManga>, filter: String, sort: LibrarySort): List<LibraryManga> {
    val f = filter.trim()
    val filtered = if (f.isEmpty()) list else list.filter { it.manga.title.contains(f, true) || it.manga.author?.contains(f, true) == true }
    return when (sort) {
        LibrarySort.TITLE -> filtered.sortedBy { it.manga.title.lowercase() }
        LibrarySort.LAST_READ -> filtered.sortedWith(compareByDescending<LibraryManga> { it.lastRead }.thenByDescending { it.manga.dateAdded })
        LibrarySort.UNREAD -> filtered.sortedWith(compareByDescending<LibraryManga> { it.unread }.thenBy { it.manga.title.lowercase() })
        LibrarySort.ADDED -> filtered.sortedByDescending { it.manga.dateAdded }
    }
}

@Composable
private fun HistoryTab() {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val installed by app.extensions.installed.collectAsState()
    val settings by app.extensions.settings.collectAsState()
    val hidden = remember(installed, settings) { app.extensions.hiddenSourceIds() }
    val items = rememberQuery(hidden) { app.db.history().filter { it.manga.source !in hidden } }
    // continuar: o capítulo pela metade, ou o seguinte se o último lido já terminou
    fun resume(h: HistoryItem) = scope.launch {
        if (!h.chapter.read) { nav.read(h.chapter.id); return@launch }
        val ordered = readingOrder(app.db.chapters(h.manga.id))
        val i = ordered.indexOfFirst { it.id == h.chapter.id }
        val next = ordered.drop(i + 1).firstOrNull { !it.read } ?: ordered.getOrNull(i + 1)
        if (next != null) nav.read(next.id) else nav.manga(h.manga.id)
    }
    // o que saiu nos últimos segundos, com as datas de leitura para desfazer
    var removed by remember { mutableStateOf(emptyMap<Long, Long>()) }
    var titles by remember { mutableStateOf(emptyList<String>()) }
    var undoKey by remember { mutableIntStateOf(0) }
    fun forget() { removed = emptyMap(); titles = emptyList() }
    fun remove(h: HistoryItem) = scope.launch {
        val dates = app.db.clearHistory(h.manga.id)
        if (dates.isEmpty()) return@launch
        removed = removed + dates
        titles = titles + h.manga.title
        undoKey++
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Histórico", fontWeight = FontWeight.Bold) }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas))
        val list = items ?: return@Column
        if (list.isEmpty()) {
            EmptyState("Nada lido ainda", "Os capítulos que você ler aparecem aqui para continuar de onde parou.")
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 12.dp)) {
            val first = list.first()
            item(key = "now-${first.manga.id}") {
                SwipeToRemove({ remove(first) }, moving()) {
                    ReadingNow(first, onResume = { resume(first) }, onOpen = { nav.manga(first.manga.id) }, onFavorite = { scope.launch { app.db.setFavorite(first.manga.id, true) } }, onRemove = { remove(first) })
                }
            }
            if (list.size > 1) item(key = "others") { Text("Lidos antes", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = moving().padding(start = 16.dp, top = 8.dp, bottom = 4.dp)) }
            items(list.drop(1), key = { it.manga.id }) { h ->
                SwipeToRemove({ remove(h) }, moving()) {
                    HistoryRow(h, onOpen = { nav.manga(h.manga.id) }, onResume = { resume(h) }, onRemove = { remove(h) })
                }
            }
        }
    }
    AnimatedVisibility(
        titles.isNotEmpty(), Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(Motion.fade()) + slideInVertically(Motion.ease(Motion.SCREEN)) { it / 2 }, exit = fadeOut(Motion.fade()),
    ) {
        val shown = remember { mutableStateOf("") }
        if (titles.isNotEmpty()) shown.value = if (titles.size == 1) "“${titles.first()}” saiu do histórico" else "${titles.size} títulos saíram do histórico"
        UndoBar(undoKey, shown.value, onUndo = { val dates = removed; forget(); scope.launch { app.db.restoreHistory(dates) } }, onDone = ::forget)
    }
    }
}

/** Os itens que ficam deslizam para o lugar novo; o que sai já foi embora com o dedo. */
private fun LazyItemScope.moving() = Modifier.animateItem(Motion.fade(), Motion.Reorder(), Motion.fade(Motion.EXIT))

private fun HistoryItem.state(): String? = when {
    chapter.read -> "Capítulo terminado"
    chapter.pageCount > 0 -> "Página ${chapter.lastPage + 1} de ${chapter.pageCount}"
    else -> null
}

/** Obra que está sendo lida agora: capa grande, progresso da obra inteira e atalhos. */
@Composable
private fun ReadingNow(h: HistoryItem, onResume: () -> Unit, onOpen: () -> Unit, onFavorite: () -> Unit, onRemove: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface1)
            .clickable(onClick = onOpen).padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("LENDO AGORA", color = AccentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
            IconButton(onRemove) { Icon(Icons.Default.Close, "Remover do histórico", tint = Muted) }
        }
        Row {
            Box(Modifier.width(96.dp)) { Cover(h.manga.source, h.manga.thumbnailUrl, Modifier.fillMaxWidth()) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(h.manga.title, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(h.chapter.name, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                h.state()?.let { Text(it, color = Muted, fontSize = 12.sp) }
                if (h.total > 0) {
                    Text("${h.readCount} de ${h.total} capítulos lidos", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    LinearProgressIndicator(
                        { h.readCount.toFloat() / h.total }, Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = AccentLight, trackColor = Color.White.copy(alpha = .12f),
                    )
                }
            }
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onResume, Modifier.weight(1f)) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                Text(if (h.chapter.read) " Próximo capítulo" else " Continuar")
            }
            OutlinedButton(onOpen, Modifier.weight(1f)) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(18.dp))
                Text(" Obra completa")
            }
        }
        if (!h.manga.favorite) {
            TextButton(onFavorite, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Text(" Adicionar à biblioteca")
            }
        } else {
            Text("Na sua biblioteca", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp).align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun HistoryRow(h: HistoryItem, onOpen: () -> Unit, onResume: () -> Unit, onRemove: () -> Unit) {
    val date = remember(h.chapter.lastRead) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(h.chapter.lastRead)) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onResume).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(56.dp).clickable(onClick = onOpen)) { Cover(h.manga.source, h.manga.thumbnailUrl, Modifier.fillMaxWidth()) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(h.manga.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(h.chapter.name, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(h.state(), date).joinToString(" · "), color = Muted, fontSize = 12.sp)
            if (h.total > 0) Text("${h.readCount}/${h.total} capítulos lidos", color = Muted, fontSize = 12.sp)
        }
        IconButton(onOpen) { Icon(Icons.AutoMirrored.Filled.MenuBook, "Ver a obra completa", tint = AccentLight) }
        IconButton(onRemove) { Icon(Icons.Default.Close, "Remover do histórico", tint = Muted) }
    }
}

@Composable
private fun BrowseTab(updates: Int) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val installed by app.extensions.installed.collectAsState()
    val settings by app.extensions.settings.collectAsState()
    val ready by app.extensions.ready.collectAsState()
    val sources = remember(installed, settings) { app.extensions.visibleSources() }
    val goToExtensions = { nav.extensions() }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Explorar fontes", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(goToExtensions) {
                    BadgedBox(badge = { if (updates > 0) Badge { Text("$updates") } }) { Icon(Icons.Default.Extension, "Extensões") }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas),
        )
        when {
            !ready -> Unit
            sources.isEmpty() -> EmptyState(
                "Nenhuma fonte instalada",
                "As fontes vêm das extensões (as mesmas do Tachiyomi/Mihon). Instale as que você usa, como Manga Livre, Mugiwaras ou MangaDex.",
            ) { Button(goToExtensions) { Text("Ver extensões") } }
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 12.dp)) {
                var lastLang: String? = null
                sources.forEach { s ->
                    if (s.lang != lastLang) {
                        lastLang = s.lang
                        item(key = "lang-${s.lang}") { Text(ExtensionManager.langName(s.lang), color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
                    }
                    item(key = s.id) {
                        Row(Modifier.fillMaxWidth().clickable { nav.source(s.id) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(Surface2), contentAlignment = Alignment.Center) {
                                Text(s.name.take(1).uppercase(), fontWeight = FontWeight.Bold, color = AccentLight)
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(s.name, fontWeight = FontWeight.SemiBold)
                                if (s.supportsLatest) Text("Populares · Recentes", color = Muted, fontSize = 12.sp) else Text("Populares", color = Muted, fontSize = 12.sp)
                            }
                            Text(s.lang.uppercase(), color = Muted, fontSize = 11.sp, modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Surface2).padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SmallLabel(text: String, color: Color = Muted) {
    Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
}
