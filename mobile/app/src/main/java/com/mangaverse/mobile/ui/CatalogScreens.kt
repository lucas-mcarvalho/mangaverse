package com.mangaverse.mobile.ui

import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.animateColorAsState
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.absoluteValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.mobile.App
import com.mangaverse.mobile.app
import com.mangaverse.mobile.ext.ExtensionManager
import com.mangaverse.mobile.ext.Genre
import com.mangaverse.mobile.ext.Genres
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

// ---------------------------------------------------------------------------------------------------------------
// Preferências do catálogo: fonte principal do Início e pesquisas recentes.

class CatalogPrefs(context: Context) {
    private val p = context.getSharedPreferences("catalog", Context.MODE_PRIVATE)

    var mainSourceId: Long
        get() = p.getLong("main_source", -1)
        set(v) = p.edit().putLong("main_source", v).apply()

    /** Fonte do Início: a escolhida, senão a primeira em português com lançamentos, senão a primeira. */
    fun mainSource(all: List<CatalogueSource>): CatalogueSource? =
        all.firstOrNull { it.id == mainSourceId }
            ?: all.firstOrNull { it.lang.startsWith("pt") && it.supportsLatest }
            ?: all.firstOrNull { it.supportsLatest }
            ?: all.firstOrNull()

    /** Biblioteca em lista em vez de grade. */
    var libraryAsList: Boolean
        get() = p.getBoolean("library_list", false)
        set(v) = p.edit().putBoolean("library_list", v).apply()

    val recentSearches: List<String>
        get() = p.getString("recent_searches", "").orEmpty().split('\n').filter { it.isNotBlank() }

    fun addRecentSearch(q: String) = saveRecent(listOf(q.trim()) + recentSearches.filterNot { it.equals(q.trim(), true) })
    fun removeRecentSearch(q: String) = saveRecent(recentSearches - q)
    fun clearRecentSearches() = saveRecent(emptyList())
    private fun saveRecent(list: List<String>) = p.edit().putString("recent_searches", list.take(15).joinToString("\n")).apply()
}

/** Cache em memória das listagens do Início, para não buscar tudo de novo a cada troca de aba (vale 15 min). */
object CatalogCache {
    private class Entry(val at: Long, val value: Any)
    private val map = ConcurrentHashMap<String, Entry>()
    private const val TTL = 15 * 60_000L

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, force: Boolean, block: suspend () -> T): T {
        map[key]?.takeIf { !force && System.currentTimeMillis() - it.at < TTL }?.let { return it.value as T }
        return block().also { map[key] = Entry(System.currentTimeMillis(), it) }
    }

    /** Primeira página de populares/recentes, já sem os títulos +18 quando o modo +18 está desligado. */
    suspend fun listing(app: App, s: CatalogueSource, listing: Listing, force: Boolean = false): List<SManga> =
        cached("${s.id}:$listing:${app.extensions.adultMode}", force) {
            val mangas = withContext(Dispatchers.IO) {
                withTimeout(45_000) { if (listing == Listing.LATEST) s.getLatestUpdates(1) else s.getPopularManga(1) }.mangas
            }
            app.adultFilter.filter(s, mangas)
        }

    suspend fun genres(s: CatalogueSource, force: Boolean = false): List<Genre> = cached("${s.id}:genres", force) {
        withContext(Dispatchers.IO) { Genres.of(s) }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Início: catálogo com destaques, lançamentos recentes, categorias, populares e novidades das outras fontes.

@Composable
fun CatalogHomeTab(openSearch: () -> Unit, goToExtensions: () -> Unit) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed by app.extensions.installed.collectAsState()
    val settings by app.extensions.settings.collectAsState()
    val ready by app.extensions.ready.collectAsState()
    val sources = remember(installed, settings) { app.extensions.visibleSources() }
    val prefs = remember { CatalogPrefs(ctx) }
    var mainId by rememberSaveable { mutableLongStateOf(prefs.mainSourceId) }
    val main = remember(sources, mainId) { prefs.mainSource(sources) }
    var tick by rememberSaveable { mutableIntStateOf(0) }
    var pickSource by remember { mutableStateOf(false) }
    var genresOpen by remember { mutableStateOf(false) }
    val hidden = remember(installed, settings) { app.extensions.hiddenSourceIds() }
    val asked = remember(hidden) { mutableStateOf(false) }
    val history = rememberQuery(hidden) { try { app.db.history().filter { it.manga.source !in hidden } } finally { asked.value = true } }

    // a abertura sai da frente quando o que está salvo foi desenhado; internet e capas ficam para depois
    val opening = LocalOpening.current
    LaunchedEffect(ready, asked.value) {
        if (opening.done) return@LaunchedEffect
        opening.library = asked.value
        opening.sources = ready
        if (!ready || !asked.value) return@LaunchedEffect
        withFrameNanos { }
        opening.ready = true
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            modifier = Modifier.enters(opening, 0, Motion.BLOCK_STAGGER),
            title = {
                Column(Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = main != null) { pickSource = true }) {
                    Masthead()
                    if (main != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(main.name, modifier = Modifier.weight(1f, fill = false), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Default.ArrowDropDown, "Trocar a fonte do catálogo", tint = Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            },
            actions = {
                IconButton(openSearch) { Icon(Icons.Default.Search, "Pesquisar") }
                IconButton({ nav.guide() }) { Nori(Pose.WAVE, Modifier.size(36.dp).semantics { contentDescription = "Guia do app com Nori" }) }
                IconButton({ nav.settings() }) { Icon(Icons.Default.Settings, "Ajustes e atualizações") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas),
        )
        when {
            !ready -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentLight) }
            main == null -> EmptyState(
                "Escolha sua primeira fonte",
                "Instale uma extensão para ver os destaques e lançamentos de um site de mangás. Toque no Nori lá em cima para abrir o guia.",
                Modifier.homeBlock(opening, 1),
            ) { Button(goToExtensions) { Text("Instalar extensões") } }
            else -> {
                val force = tick > 0
                val popular = rememberLoad(main.id, tick) { CatalogCache.listing(app, main, Listing.POPULAR, force) }
                NoriRefresh(tick > 0 && popular.loading, { tick++ }, Modifier.fillMaxSize()) {
                val others = remember(sources, main) {
                    sources.filter { it.id != main.id }
                        .sortedBy { if (it.lang == main.lang) 0 else 1 }
                        .take(4)
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
                    item(key = "featured-${main.id}") {
                        Box(Modifier.homeBlock(opening, 0)) {
                            ListingContent(popular, height = 216.dp) { list ->
                                Spotlight(list.take(8), main.id, onAll = { nav.source(main.id, Listing.POPULAR) }) { manga ->
                                    openRemote(app, nav, main.id, manga, scope)
                                }
                            }
                        }
                    }

                    val reading = history.orEmpty().take(12)
                    if (reading.isNotEmpty()) item(key = "reading") {
                        val cascade = rememberCascade("reading")
                        Section("Continue lendo", onSeeAll = null, block = 1) {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                itemsIndexed(reading, key = { _, it -> it.manga.id }) { i, h ->
                                    TitleCard(
                                        h.manga.title, h.manga.source, h.manga.thumbnailUrl, subtitle = h.chapter.name,
                                        progress = if (h.total > 0) h.readCount.toFloat() / h.total else null, width = 108.dp,
                                        modifier = Modifier.cascade(cascade, i), onContinue = { scope.launch { continueReading(app, nav, h.manga.id) } },
                                    ) { nav.manga(h.manga.id) }
                                }
                            }
                        }
                    }

                    if (main.supportsLatest) item(key = "latest-${main.id}") {
                        MangaRow("Lançamentos recentes", main.name, main, Listing.LATEST, tick, block = 2)
                    }

                    item(key = "genres-${main.id}") {
                        Box(Modifier.homeBlock(opening, 3)) { GenresSection(main, tick, onOpenAll = { genresOpen = true }) }
                    }

                    item(key = "popular-${main.id}") {
                        Section("Populares", subtitle = main.name, onSeeAll = { nav.source(main.id, Listing.POPULAR) }, block = 4) {
                            ListingContent(popular) { list -> MangaLazyRow(list.drop(8).ifEmpty { list }, main.id, "popular-${main.id}") }
                        }
                    }

                    others.forEachIndexed { i, s ->
                        item(key = "other-${s.id}") {
                            MangaRow(
                                if (s.supportsLatest) "Novidades em ${s.name}" else "Populares em ${s.name}", ExtensionManager.langName(s.lang),
                                s, if (s.supportsLatest) Listing.LATEST else Listing.POPULAR, tick, block = 5 + i,
                            )
                        }
                    }

                    item(key = "all-sources") {
                        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                            TextButton({ pickSource = true }) { Text("Trocar a fonte do catálogo (${sources.size} instalada(s))") }
                        }
                    }
                }
                }
            }
        }
    }

    if (pickSource && sources.isNotEmpty()) {
        SourcePickerSheet(sources, main?.id, onClose = { pickSource = false }) { s ->
            prefs.mainSourceId = s.id
            mainId = s.id
            pickSource = false
        }
    }
    if (genresOpen && main != null) {
        val genres = rememberLoad(main.id) { CatalogCache.genres(main) }
        GenresSheet(genres.data.orEmpty(), selected = null, onClose = { genresOpen = false }) { g ->
            genresOpen = false
            nav.source(main.id, genre = g.index)
        }
    }
}

@Composable
private fun Section(title: String, subtitle: String? = null, onSeeAll: (() -> Unit)?, block: Int? = null, content: @Composable () -> Unit) {
    // no celular as capas já sobem em cascata: aqui só o título entra com os blocos; no Windows a fileira vem inteira
    val opening = LocalOpening.current
    val enter = if (block == null) Modifier else Modifier.homeBlock(opening, block)
    val whole = opening.entrance == Entrance.PANELS
    Column((if (whole) enter else Modifier).padding(top = 14.dp)) {
        Row((if (whole) Modifier else enter).fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontFamily = DisplayFace, fontSize = 21.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, color = Muted, fontSize = 12.sp, maxLines = 1)
            }
            if (onSeeAll != null) TextButton(onSeeAll) { Text("Ver tudo", color = AccentLight) }
        }
        content()
    }
}

/** Conteúdo de uma listagem: esqueleto enquanto carrega, erro com "tentar de novo", ou [content]. */
@Composable
private fun ListingContent(load: Load<List<SManga>>, height: androidx.compose.ui.unit.Dp = 200.dp, content: @Composable (List<SManga>) -> Unit) {
    val data = load.data
    when {
        data != null && data.isEmpty() -> Text("A fonte não devolveu títulos.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        data != null -> content(data)
        load.error != null -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(load.error!!, color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TextButton({ load.reload() }) { Text("Tentar de novo") }
        }
        else -> Row(Modifier.padding(horizontal = 12.dp).height(height), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(4) { Box(Modifier.width(108.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Surface2)) }
        }
    }
}

@Composable
private fun MangaLazyRow(list: List<SManga>, sourceId: Long, id: String) {
    val cascade = rememberCascade(id)
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(list.take(24), key = { _, m -> m.url }) { i, m ->
            TitleCard(m.title, sourceId, m.thumbnail_url, width = 108.dp, modifier = Modifier.cascade(cascade, i)) { openRemote(app, nav, sourceId, m, scope) }
        }
    }
}

/** Fileira de uma listagem (populares/lançamentos) de uma fonte, com "Ver tudo". */
@Composable
private fun MangaRow(title: String, subtitle: String?, source: CatalogueSource, listing: Listing, tick: Int, block: Int) {
    val nav = LocalNav.current
    val app = LocalContext.current.app
    val load = rememberLoad(source.id, listing, tick) { CatalogCache.listing(app, source, listing, tick > 0) }
    Section(title, subtitle, onSeeAll = { nav.source(source.id, listing) }, block = block) {
        ListingContent(load) { list -> MangaLazyRow(list, source.id, "$listing-${source.id}") }
    }
}

/**
 * Destaques que trocam como página: o cartão fica no lugar, a capa que sai vira pela borda esquerda e a nova chega pela
 * direita, com o título subindo por trás de uma máscara. Segue o dedo; ao soltar, termina no tempo do destaque.
 */
@Composable
private fun Spotlight(list: List<SManga>, sourceId: Long, onAll: () -> Unit, onOpen: (SManga) -> Unit) {
    val pager = rememberPagerState { list.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        HorizontalPager(
            state = pager, contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 12.dp,
            flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Motion.ease(Motion.SPOTLIGHT)),
            key = { list[it].url },
        ) { index ->
            val manga = list[index]
            // 0 parado; positivo saindo pela esquerda, negativo chegando pela direita
            fun away() = (pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
            var loaded by remember { mutableStateOf(false) }
            val color by animateColorAsState(rememberCoverColor(sourceId, manga.thumbnail_url, loaded) ?: Surface2, Motion.ease(Motion.TINT), label = "Cor da capa")
            Row(
                Modifier.fillMaxWidth().graphicsLayer {
                    val d = away()
                    // o pager empurra a página; aqui ela volta para o lugar, e o que se move é a capa e o título
                    translationX = if (d.absoluteValue < 1f) d * (size.width + 12.dp.toPx()) else 0f
                    alpha = if (d > 0f) 1f - ((d - .5f) * 2f).coerceIn(0f, 1f) else if (d <= -1f) 0f else 1f
                }.zIndex(-index.toFloat()).clip(RoundedCornerShape(12.dp)).drawBehind { drawRect(color) }.background(Color.Black.copy(alpha = .28f))
                    .inkPanel().coverTap { onOpen(manga) }.padding(horizontal = 16.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 14.dp).clipToBounds().graphicsLayer {
                    val d = away()
                    translationY = if (d < 0f) -d * size.height else 0f
                    alpha = 1f - (d * 2f).coerceIn(0f, 1f)
                }) {
                    Text("EM ALTA", color = AccentLight, fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 2.sp)
                    Text(
                        (index + 1).toString().padStart(2, '0'), fontFamily = DisplayFace, fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.Black, fontSize = 48.sp, lineHeight = 48.sp, color = AccentLight,
                    )
                    Text(manga.title, fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontSize = 23.sp,
                        lineHeight = 25.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = Color.White)
                    manga.genre?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = Color(0xFFD5DBE6), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                Box(Modifier.weight(.78f), contentAlignment = Alignment.Center) {
                    Cover(sourceId, manga.thumbnail_url, Modifier.widthIn(max = 136.dp).fillMaxWidth().graphicsLayer {
                        val d = away()
                        rotationZ = 4f
                        if (d > 0f) {
                            transformOrigin = TransformOrigin(0f, .5f)
                            cameraDistance = 10f
                            rotationY = -100f * d
                            alpha = if (d > .9f) 0f else 1f
                        } else {
                            translationX = -d * size.width * 1.1f
                            rotationZ = 4f - 10f * d
                        }
                    }) { loaded = true }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f, fill = false).widthIn(max = 132.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(list.size) { i ->
                    Box(Modifier.weight(1f).clickable(onClickLabel = "Ver o destaque ${i + 1}") { scope.launch { pager.animateScrollToPage(i, animationSpec = Motion.ease(Motion.SPOTLIGHT)) } }.padding(vertical = 10.dp).height(3.dp).graphicsLayer {
                        val distance = (pager.currentPage - i + pager.currentPageOffsetFraction).absoluteValue
                        alpha = 1f - .78f * distance.coerceAtMost(1f)
                    }.background(AccentLight))
                }
            }
            Spacer(Modifier.weight(.2f))
            TextButton(onAll) { Text("Ver tudo em alta") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenresSection(source: CatalogueSource, tick: Int, onOpenAll: () -> Unit) {
    val nav = LocalNav.current
    val load = rememberLoad(source.id, tick) { CatalogCache.genres(source, tick > 0) }
    val list = load.data ?: return
    if (list.isEmpty()) return
    Section("Categorias", subtitle = source.name, onSeeAll = if (list.size > 14) onOpenAll else null) {
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            list.take(14).forEach { g -> Pill(g.name, false) { nav.source(source.id, genre = g.index) } }
        }
    }
}

/** Escolha da fonte do catálogo do Início. */
@Composable
private fun SourcePickerSheet(sources: List<CatalogueSource>, selected: Long?, onClose: () -> Unit, onPick: (CatalogueSource) -> Unit) {
    ModalBottomSheet(onClose, containerColor = Surface1) {
        Column(Modifier.padding(bottom = 20.dp)) {
            Text("Fonte do catálogo", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(horizontal = 16.dp))
            Text("Os destaques, lançamentos e categorias do Início vêm desta fonte.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                items(sources, key = { it.id }) { s ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(s) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                listOf(ExtensionManager.langName(s.lang), if (s.supportsLatest) "Populares · Lançamentos" else "Populares").joinToString(" · "),
                                color = Muted, fontSize = 12.sp,
                            )
                        }
                        if (s.id == selected) Icon(Icons.Default.Check, "Selecionada", tint = AccentLight)
                    }
                }
            }
        }
    }
}
