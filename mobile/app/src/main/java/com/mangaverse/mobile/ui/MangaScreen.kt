package com.mangaverse.mobile.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.SizeTransform
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.filled.Block
import com.mangaverse.mobile.data.ExternalChapters
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mangaverse.mobile.reader.ZoomState
import com.mangaverse.mobile.reader.zoomGestures
import com.mangaverse.mobile.reader.zoomLayer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import com.mangaverse.mobile.MainActivity
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.Chapter
import com.mangaverse.mobile.data.CoverModel
import com.mangaverse.mobile.data.DownloadTask
import com.mangaverse.mobile.data.Manga
import com.mangaverse.mobile.data.ReleaseForecast
import com.mangaverse.mobile.data.STATUS_LABEL
import com.mangaverse.mobile.data.readingOrder
import com.mangaverse.mobile.data.refreshManga
import com.mangaverse.mobile.ext.ExtensionManager
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

@Composable
fun MangaScreen(mangaId: Long, handle: SavedStateHandle) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val manga = rememberQuery(mangaId) { app.db.getManga(mangaId) }
    val chapters = rememberQuery(mangaId) { app.db.chapters(mangaId) }
    val installed by app.extensions.installed.collectAsState()
    val source = remember(manga?.source, installed) { manga?.let { app.extensions.source(it.source) } }
    val queue by app.downloads.queue.collectAsState()
    val downloaded by app.downloads.downloaded.collectAsState()

    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var menu by remember { mutableStateOf(false) }
    // MangaDex: capítulos que só existem no site oficial (MANGA Plus…) e não abrem no app
    var externals by remember { mutableStateOf(emptyMap<Long, String>()) }
    var externalDialog by remember { mutableStateOf<Chapter?>(null) }
    var coverOpen by remember { mutableStateOf(false) }
    var chapterQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(chapters, source) {
        val chs = chapters
        if (chs.isNullOrEmpty() || !ExternalChapters.isMangaDex(source)) return@LaunchedEffect
        externals = ExternalChapters.lookup(app, chs)
    }

    fun refresh(details: Boolean) {
        val m = manga ?: return
        if (refreshing) return
        refreshing = true
        error = null
        scope.launch {
            try {
                val added = refreshManga(app, m, details)
                if (added > 0 && !chapters.isNullOrEmpty()) snackbar.showSnackbar("$added capítulo(s) novo(s)")
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.friendly()
            } finally {
                refreshing = false
            }
        }
    }

    // primeira abertura: busca detalhes e capítulos na fonte
    var firstLoad by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(manga != null, chapters != null, source != null) {
        val m = manga ?: return@LaunchedEffect
        if (chapters == null || source == null || !firstLoad) return@LaunchedEffect
        firstLoad = false
        if (!m.initialized || chapters.isEmpty()) refresh(details = true)
    }

    // capítulos novos já vistos aqui não viram notificação
    LaunchedEffect(mangaId, chapters) { app.notifications.seen(mangaId) }

    val m = manga
    // espera também os capítulos: com a lista ainda vazia, a posição da rolagem guardada se perderia (voltava ao topo)
    if (m == null || chapters == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentLight) }
        return
    }
    val list = chapters
    val ordered = remember(list) { readingOrder(list) }
    val forecast = remember(list, m.status) { ReleaseForecast.forecast(list, m.status) }
    val shown = remember(ordered, newestFirst, chapterQuery) {
        matchChapters(if (newestFirst) ordered.asReversed() else ordered, chapterQuery)
    }
    val searching = chapterQuery.isNotBlank()
    val listState = rememberLazyListState()
    // o cabeçalho encolhe com a rolagem; lido só no desenho, para rolar sem refazer a tela
    val collapse = remember(listState) { { headerCollapse(listState) } }
    // página que abre já rolada: a capa não tem para onde voar
    LaunchedEffect(Unit) { if (listState.firstVisibleItemIndex > 0) nav.flight.abandon() }
    DisposableEffect(Unit) { onDispose { nav.flight.cancel() } }
    // posição do cabeçalho "N capítulo(s)": os itens antes dele variam (aviso, erro, carregando…)
    val chaptersHeadIndex = 3 + listOf(externals.isNotEmpty(), source == null, refreshing, error != null).count { it }
    // ao digitar na busca de capítulo, sobe a lista até ela para os resultados aparecerem acima do teclado
    var scrolledQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(chapterQuery) {
        if (chapterQuery == scrolledQuery) return@LaunchedEffect // só voltou para a tela: não mexe na posição
        scrolledQuery = chapterQuery
        if (chapterQuery.isNotBlank()) listState.animateScrollToItem(chaptersHeadIndex)
    }
    // voltando do leitor: fica exatamente onde estava; se o último capítulo lido não está à vista, vai até ele
    LaunchedEffect(Unit) {
        val last = handle.remove<Long>(MainActivity.LAST_CHAPTER) ?: return@LaunchedEffect
        val position = shown.indexOfFirst { it.id == last }
        if (position < 0) return@LaunchedEffect
        val info = snapshotFlow { listState.layoutInfo }.first { it.totalItemsCount > 0 }
        val visible = info.visibleItemsInfo.any { it.key == last && it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset }
        if (!visible) {
            val index = info.totalItemsCount - shown.size + position
            listState.scrollToItem(index, -(info.viewportEndOffset - info.viewportStartOffset) / 3)
        }
    }
    val queued = remember(queue) { queue.associateBy { it.chapterId } }
    val selecting = selected.isNotEmpty()

    fun download(chs: List<Chapter>) {
        if (chs.isEmpty()) return
        val skipped = chs.count { it.id in externals }
        val chs = chs.filter { it.id !in externals }
        if (skipped > 0) scope.launch { snackbar.showSnackbar("$skipped capítulo(s) oficial(is) do site externo ficaram de fora (não dá para baixar).") }
        if (chs.isEmpty()) return
        if (source == null) {
            scope.launch { snackbar.showSnackbar("Instale a extensão da fonte para baixar.") }
            return
        }
        app.downloads.enqueue(m, chs)
        scope.launch { snackbar.showSnackbar("${chs.size} capítulo(s) na fila de download") }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selecting) {
                val sel = list.filter { it.id in selected }
                TopAppBar(
                    navigationIcon = { IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, "Cancelar seleção") } },
                    title = { Text("${selected.size} selecionado(s)") },
                    actions = {
                        IconButton({ selected = list.map { it.id }.toSet() }) { Icon(Icons.Default.SelectAll, "Selecionar todos") }
                        IconButton({ scope.launch { app.db.markRead(selected, true) }; selected = emptySet() }) { Icon(Icons.Default.DoneAll, "Marcar como lido") }
                        IconButton({ scope.launch { app.db.markRead(selected, false) }; selected = emptySet() }) { Icon(Icons.Default.RemoveDone, "Marcar como não lido") }
                        IconButton({ download(readingOrder(sel)); selected = emptySet() }) { Icon(Icons.Default.Download, "Baixar") }
                        IconButton({ app.downloads.delete(m.id, selected); selected = emptySet() }) { Icon(Icons.Outlined.DeleteOutline, "Apagar downloads") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Surface2),
                )
            } else {
                TopAppBar(
                    navigationIcon = { IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                    title = { CompactHeader(m, collapse) },
                    actions = {
                        if (source is HttpSource) IconButton({
                            val url = runCatching { source.getMangaUrl(m.toSManga()) }.getOrDefault(source.baseUrl)
                            nav.webView(url, source.id)
                        }) { Icon(Icons.Default.Public, "Abrir no site") }
                        IconButton({ refresh(details = true) }, enabled = !refreshing && source != null) { Icon(Icons.Default.Refresh, "Atualizar") }
                        DownloadsAction(queue.size)
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Mais opções") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Caçar a melhor fonte") }, { menu = false; nav.sourceHunt(m.id) })
                                val unread = ordered.filter { !it.read && it.id !in downloaded }
                                DropdownMenuItem({ Text("Baixar os próximos 5 não lidos") }, { menu = false; download(unread.take(5)) })
                                DropdownMenuItem({ Text("Baixar todos os não lidos") }, { menu = false; download(unread) })
                                DropdownMenuItem({ Text("Baixar todos") }, { menu = false; download(ordered.filter { it.id !in downloaded }) })
                                DropdownMenuItem({ Text("Marcar todos como lidos") }, { menu = false; scope.launch { app.db.markRead(list.map { it.id }, true) } })
                                DropdownMenuItem({ Text("Marcar todos como não lidos") }, { menu = false; scope.launch { app.db.markRead(list.map { it.id }, false) } })
                                DropdownMenuItem({ Text("Apagar todos os downloads") }, { menu = false; app.downloads.delete(m.id, list.map { it.id }) })
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas),
                )
            }
        },
    ) { pad ->
        // imePadding: com o teclado aberto (busca de capítulo), a lista encolhe e o campo e os resultados ficam visíveis
        LazyColumn(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "header") { Header(m, source?.name ?: app.extensions.sourceName(m.source), source?.lang, forecast, collapse, onCoverClick = { coverOpen = true }) }
            item(key = "actions") {
                Actions(
                    m, ordered,
                    onFavorite = { scope.launch { app.db.setFavorite(m.id, !m.favorite) } },
                    onRead = { c -> if (c.id in externals) externalDialog = c else nav.read(c.id) },
                )
            }
            if (externals.isNotEmpty()) item(key = "externals") {
                Column(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF59E0B).copy(alpha = .12f)).padding(12.dp),
                ) {
                    Text(
                        "${externals.size} capítulo(s) são oficiais do ${ExternalChapters.siteName(externals.values.first())}. " +
                            "A MangaDex só guarda o link, sem as páginas, então eles não abrem aqui (erro 403).",
                        fontSize = 13.sp, color = Color(0xFFFCD34D),
                    )
                    TextButton({ nav.search(m.title) }) { Text("Procurar \"${m.title}\" em outras fontes") }
                    TextButton({ nav.sourceHunt(m.id) }) { Text("Caçar a melhor fonte (testa extensões novas)") }
                }
            }
            if (source == null) item(key = "missing") { MissingSource(m.source) }
            item(key = "desc") { Description(m) }
            if (refreshing) item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = AccentLight) }
            error?.let { e ->
                item(key = "error") {
                    Column(Modifier.padding(16.dp)) {
                        Text(e, color = Color(0xFFF87171), fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ refresh(details = !m.initialized) }) { Text("Tentar de novo") }
                            if (source is HttpSource) OutlinedButton({ nav.webView(source.baseUrl, source.id) }) { Text("Abrir o site") }
                        }
                    }
                }
            }
            item(key = "chapters-head") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (searching) "Capítulos · ${shown.size} de ${list.size}" else "Capítulos · ${list.size}",
                        fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontSize = 20.sp, modifier = Modifier.weight(1f),
                    )
                    IconButton({ newestFirst = !newestFirst }) { Icon(Icons.Default.SwapVert, if (newestFirst) "Mais novos primeiro" else "Mais antigos primeiro") }
                }
            }
            if (list.size > 1) item(key = "chapter-search") { ChapterSearch(chapterQuery) { chapterQuery = it } }
            if (searching && shown.isEmpty()) item(key = "chapter-none") {
                Text(
                    "Nenhum capítulo com “${chapterQuery.trim()}”.", color = Muted, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                )
            }
            items(shown, key = { it.id }) { c ->
                ChapterRow(
                    c, selected = c.id in selected, downloaded = c.id in downloaded, task = queued[c.id],
                    external = externals[c.id]?.let(ExternalChapters::siteName),
                    onClick = { if (selecting) selected = selected.toggle(c.id) else if (c.id in externals) externalDialog = c else nav.read(c.id) },
                    onLongClick = { selected = selected.toggle(c.id) },
                    onDownload = { download(listOf(c)) },
                    onCancel = { app.downloads.cancel(c.id) },
                    onRetry = { app.downloads.retry(c.id) },
                    onDelete = { app.downloads.delete(m.id, listOf(c.id)) },
                )
            }
        }
    }

    if (coverOpen && !m.thumbnailUrl.isNullOrBlank()) CoverViewer(m) { coverOpen = false }

    externalDialog?.let { c ->
        val url = externals[c.id].orEmpty()
        ExternalDialog(
            c, url, m.title,
            onSearch = { externalDialog = null; nav.search(m.title) },
            onDismiss = { externalDialog = null },
        )
    }
}

@Composable
private fun ExternalDialog(c: Chapter, url: String, title: String, onSearch: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(c.name) },
        text = {
            Text(
                "Este capítulo é oficial do ${ExternalChapters.siteName(url)}: a MangaDex não tem as páginas, só o link, " +
                    "então ele não abre no MangaVerse.\n\nProcure \"$title\" em outra fonte (ex.: Mugiwaras Oficial para One Piece) e leia aqui mesmo.",
            )
        },
        confirmButton = { TextButton({ onSearch() }) { Text("Procurar em outras fontes") } },
        dismissButton = { TextButton({ onDismiss() }) { Text("Fechar") } },
    )
}

private fun Set<Long>.toggle(id: Long) = if (id in this) this - id else this + id

/** 0 com o cabeçalho inteiro à vista, 1 quando ele já saiu da tela. */
private fun headerCollapse(list: LazyListState): Float {
    if (list.firstVisibleItemIndex > 0) return 1f
    val height = list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return 0f
    return (list.firstVisibleItemScrollOffset / (height * .8f).coerceAtLeast(1f)).coerceIn(0f, 1f)
}

/** Na barra de cima, depois que o cabeçalho encolhe: capa pequena e título. */
@Composable
private fun CompactHeader(m: Manga, collapse: () -> Float) {
    Row(
        Modifier.graphicsLayer {
            val shown = ((collapse() - .55f) / .45f).coerceIn(0f, 1f)
            alpha = shown
            if (!Motion.reduced) translationY = (1f - shown) * 14.dp.toPx()
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!m.thumbnailUrl.isNullOrBlank()) Cover(m.source, m.thumbnailUrl, Modifier.width(28.dp))
        Text(m.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 17.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun Header(m: Manga, sourceName: String, lang: String?, forecast: ReleaseForecast.Result?, collapse: () -> Float, onCoverClick: () -> Unit) {
    val flight = LocalNav.current.flight
    var loaded by remember(m.thumbnailUrl) { mutableStateOf(false) }
    val tint by animateColorAsState(rememberCoverColor(m.source, m.thumbnailUrl, loaded) ?: Surface2, Motion.ease(Motion.TINT), label = "Cor da capa")
    Box(Modifier.fillMaxWidth().drawBehind { drawRect(Brush.verticalGradient(listOf(tint, Canvas))) }) {
        Row(Modifier.padding(16.dp)) {
            val hasCover = !m.thumbnailUrl.isNullOrBlank()
            // toque na capa: abre em tela cheia
            Box(
                Modifier.width(112.dp).onGloballyPositioned { if (flight.trip != null) flight.land(it) }
                    .graphicsLayer {
                        alpha = if (hasCover && flight.hidesHeader) 0f else 1f
                        if (Motion.reduced) return@graphicsLayer
                        // encolhe na direção da barra, onde a capa pequena aparece
                        val c = collapse()
                        transformOrigin = TransformOrigin(.3f, 1f)
                        scaleX = 1f - .45f * c
                        scaleY = scaleX
                    }
                    .then(if (hasCover) Modifier.coverTap(onCoverClick) else Modifier),
            ) {
                Cover(m.source, m.thumbnailUrl, Modifier.fillMaxWidth()) { loaded = true }
                if (hasCover) Icon(
                    Icons.Default.ZoomIn, "Ver a capa", tint = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = .55f)).padding(4.dp).size(16.dp),
                )
            }
            Column(Modifier.padding(start = 14.dp).weight(1f).graphicsLayer { alpha = 1f - collapse() * .8f }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(m.title, fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontSize = 24.sp, lineHeight = 26.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                val people = listOfNotNull(m.author, m.artist?.takeIf { it != m.author }).filter { it.isNotBlank() }
                if (people.isNotEmpty()) Text(people.joinToString(" · "), color = Muted, fontSize = 13.sp, maxLines = 2)
                STATUS_LABEL[m.status]?.let { Text(it, color = Muted, fontSize = 13.sp) }
                forecast?.let { NextRelease(it) }
                Text(sourceName + (lang?.let { " · ${ExtensionManager.langName(it)}" } ?: ""), color = AccentLight, fontSize = 13.sp)
            }
        }
    }
}

/** Por onde continuar: o capítulo lido mais recentemente se não terminou; senão, o primeiro não lido depois dele. */
internal fun resumeChapter(ordered: List<Chapter>): Chapter? {
    val last = ordered.filter { it.lastRead > 0 }.maxByOrNull { it.lastRead }
    return when {
        last != null && !last.read -> last
        last != null -> ordered.drop(ordered.indexOf(last) + 1).firstOrNull { !it.read } ?: ordered.firstOrNull { !it.read }
        else -> ordered.firstOrNull { !it.read }
    }
}

@Composable
private fun Actions(m: Manga, ordered: List<Chapter>, onFavorite: () -> Unit, onRead: (Chapter) -> Unit) {
    val resume = remember(ordered) { resumeChapter(ordered) }
    val scope = rememberCoroutineScope()
    // só o toque em "Adicionar" solta os pontos: abrir a página ou tirar da biblioteca, não
    val burst = remember { Animatable(1f) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton({
            if (!m.favorite && !Motion.reduced) scope.launch { burst.snapTo(0f); burst.animateTo(1f, Motion.linear(Motion.SPOTLIGHT)) }
            onFavorite()
        }, Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
            AnimatedContent(
                m.favorite, Modifier.favoriteDots({ burst.value }, AccentLight),
                transitionSpec = {
                    val enter = if (targetState) scaleIn(Motion.Favorite(), initialScale = .45f) + fadeIn(Motion.fade()) else fadeIn(Motion.fade())
                    (enter togetherWith fadeOut(Motion.fade())).using(SizeTransform(clip = false))
                },
                label = "Favorito",
            ) { favorite ->
                Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null,
                    Modifier.size(18.dp), tint = if (favorite) AccentLight else Color.White)
            }
            Spacer(Modifier.width(6.dp))
            Text(if (m.favorite) "Na biblioteca" else "Adicionar", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (resume != null) {
            val started = ordered.any { it.lastRead > 0 || it.read }
            Button({ onRead(resume) }, Modifier.weight(1.3f)) {
                Text(if (started) "Continuar · ${resume.shortName()}" else "Começar a ler", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else if (ordered.isNotEmpty()) {
            Button({ onRead(ordered.first()) }, Modifier.weight(1.3f)) { Text("Ler de novo", maxLines = 1) }
        }
    }
}

/** Previsão do próximo capítulo (estimada pelo ritmo dos últimos lançamentos: as fontes não dão a data). */
@Composable
private fun NextRelease(f: ReleaseForecast.Result) {
    val formatter = remember { DateTimeFormatter.ofPattern("EEE, d 'de' MMM", Locale.forLanguageTag("pt-BR")) }
    val day = when (f.daysUntil) {
        0L -> "hoje"
        1L -> "amanhã"
        else -> f.date.format(formatter)
    }
    Text(
        buildAnnotatedString {
            if (f.late) withStyle(SpanStyle(color = Color(0xFFFCD34D))) { append("Próximo cap. atrasado: a previsão era $day") }
            else {
                append("Próximo cap.: ")
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) { append(day) }
            }
            append(" · ${ReleaseForecast.cadenceLabel(f.intervalDays)}")
        },
        color = Muted, fontSize = 13.sp, lineHeight = 17.sp,
    )
}

private fun Chapter.shortName(): String = if (number >= 0) "Cap. ${if (number % 1f == 0f) number.toInt().toString() else number.toString()}" else name

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Description(m: Manga) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(16.dp).animateContentSize()) {
        m.description?.takeIf { it.isNotBlank() }?.let {
            Text(
                it.trim(), color = Color(0xFFD4D4D8), fontSize = 14.sp, maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { expanded = !expanded },
            )
            Spacer(Modifier.height(8.dp))
        }
        if (m.genres.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                m.genres.take(if (expanded) 50 else 8).forEach {
                    Text(it, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(Surface2).padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun MissingSource(sourceId: Long) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val ext = remember { app.extensions.extensionForSource(sourceId) }
    var installing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(12.dp)).background(Surface2).padding(14.dp)) {
        Text("A extensão desta fonte não está instalada", fontWeight = FontWeight.SemiBold)
        Text("Os capítulos baixados continuam legíveis. Para atualizar ou ler online, instale a extensão.", color = Muted, fontSize = 13.sp)
        error?.let { Text(it, color = Color(0xFFF87171), fontSize = 12.sp) }
        if (ext != null) {
            Spacer(Modifier.height(8.dp))
            Button({
                installing = true
                error = null
                scope.launch {
                    try { app.extensions.install(ext) } catch (e: Throwable) { error = e.friendly() }
                    installing = false
                }
            }, enabled = !installing) { Text(if (installing) "Instalando…" else "Instalar ${ext.name}") }
        }
    }
}

@Composable
private fun ChapterRow(
    c: Chapter, selected: Boolean, downloaded: Boolean, task: DownloadTask?, external: String? = null,
    onClick: () -> Unit, onLongClick: () -> Unit, onDownload: () -> Unit, onCancel: () -> Unit, onRetry: () -> Unit, onDelete: () -> Unit,
) {
    val date = remember(c.dateUpload) { if (c.dateUpload > 0) DateFormat.getDateInstance(DateFormat.SHORT).format(Date(c.dateUpload)) else null }
    Row(
        Modifier.fillMaxWidth().background(if (selected) Accent.copy(alpha = .22f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).alpha(if (c.read) .45f else 1f)) {
            Text(c.name, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val info = listOfNotNull(
                external?.let { "Só no $it" }, date, c.scanlator?.takeIf { it.isNotBlank() },
                if (!c.read && c.lastPage > 0 && c.pageCount > 0) "Página ${c.lastPage + 1}/${c.pageCount}" else null,
            )
            if (info.isNotEmpty()) Text(info.joinToString(" · "), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (external != null) Icon(Icons.Default.Block, "Não abre no app: procure em outra fonte", tint = Color(0xFFF59E0B), modifier = Modifier.padding(12.dp).size(20.dp))
        else DownloadButton(downloaded, task, onDownload, onCancel, onRetry, onDelete)
    }
}

private enum class DownloadStep { NONE, WAITING, RUNNING, ERROR, DONE }

/** Baixar → anel com o progresso → check. O botão é sempre o mesmo, então o foco não se perde no caminho. */
@Composable
private fun DownloadButton(
    downloaded: Boolean, task: DownloadTask?, onDownload: () -> Unit, onCancel: () -> Unit, onRetry: () -> Unit, onDelete: () -> Unit,
) {
    val step = when {
        downloaded -> DownloadStep.DONE
        task == null -> DownloadStep.NONE
        task.state == DownloadTask.State.ERROR -> DownloadStep.ERROR
        task.state == DownloadTask.State.RUNNING && task.total > 0 -> DownloadStep.RUNNING
        else -> DownloadStep.WAITING
    }
    val done by animateFloatAsState(if (step == DownloadStep.RUNNING) task!!.done.toFloat() / task.total else if (step == DownloadStep.DONE) 1f else 0f, Motion.ease(Motion.SCREEN), label = "Baixado")
    IconButton({
        when (step) {
            DownloadStep.NONE -> onDownload()
            DownloadStep.WAITING, DownloadStep.RUNNING -> onCancel()
            DownloadStep.ERROR -> onRetry()
            DownloadStep.DONE -> onDelete()
        }
    }) {
        AnimatedContent(
            step,
            transitionSpec = {
                val enter = if (targetState == DownloadStep.DONE) scaleIn(Motion.Badge(), initialScale = .3f) + fadeIn(Motion.fade())
                else scaleIn(Motion.ease(Motion.RING), initialScale = .6f) + fadeIn(Motion.fade(Motion.RING))
                (enter togetherWith fadeOut(Motion.fade())).using(SizeTransform(clip = false))
            },
            contentAlignment = Alignment.Center, label = "Download",
        ) { s ->
            when (s) {
                DownloadStep.NONE -> Icon(Icons.Outlined.DownloadForOffline, "Baixar", tint = Muted)
                DownloadStep.WAITING -> CircularProgressIndicator(Modifier.size(22.dp).semantics { contentDescription = "Na fila (toque para cancelar)" }, color = Muted, strokeWidth = 2.dp)
                DownloadStep.RUNNING -> CircularProgressIndicator({ done }, Modifier.size(22.dp).semantics { contentDescription = "Baixando (toque para cancelar)" }, color = AccentLight, strokeWidth = 2.dp)
                DownloadStep.ERROR -> Icon(Icons.Default.ErrorOutline, "Falhou: ${task?.error} (toque para tentar de novo)", tint = Color(0xFFF87171))
                DownloadStep.DONE -> Icon(Icons.Default.CheckCircle, "Baixado (toque para apagar)", tint = AccentLight)
            }
        }
    }
}

/**
 * Filtra os capítulos pela busca: número exato primeiro, depois os que começam com o que foi digitado ("10" acha 10,
 * 100, 105…), e por fim os que têm o texto no nome.
 */
internal fun matchChapters(list: List<Chapter>, query: String): List<Chapter> {
    val q = query.trim().replace(',', '.')
    if (q.isEmpty()) return list
    val num = q.toFloatOrNull()
    val exact = if (num != null) list.filter { it.number == num } else emptyList()
    val prefix = if (num != null) list.filter { it.number >= 0 && it.number != num && it.numberText().startsWith(q) } else emptyList()
    val taken = (exact + prefix).mapTo(HashSet()) { it.id }
    val byName = list.filter { it.id !in taken && it.name.contains(q, ignoreCase = true) }
    return exact + prefix + byName
}

private fun Chapter.numberText(): String = if (number % 1f == 0f) number.toInt().toString() else number.toString()

@Composable
private fun ChapterSearch(query: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        query, onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        singleLine = true,
        placeholder = { Text("Número do capítulo (ex.: 105)", color = Muted) },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ onChange(""); focus.clearFocus() }) { Icon(Icons.Default.Close, "Limpar busca") } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = RoundedCornerShape(12.dp),
    )
}

/** Capa em tela cheia: pinça ou toque duplo para zoom, toque simples ou "voltar" para fechar. */
@Composable
private fun CoverViewer(m: Manga, onClose: () -> Unit) {
    val zoom = remember { ZoomState() }
    val scope = rememberCoroutineScope()
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(
                CoverModel(m.source, m.thumbnailUrl.orEmpty()), "Capa de ${m.title}",
                Modifier.fillMaxSize()
                    .onSizeChanged { zoom.size = it }
                    .zoomGestures(zoom)
                    .pointerInput(zoom) {
                        detectTapGestures(onDoubleTap = { zoom.toggle(scope, it) }, onTap = { if (!zoom.zoomed) onClose() })
                    }
                    .zoomLayer(zoom),
                contentScale = ContentScale.Fit,
            )
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .7f), Color.Transparent)))
                    .statusBarsPadding().padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(m.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClose) { Icon(Icons.Default.Close, "Fechar", tint = Color.White) }
            }
        }
    }
}
