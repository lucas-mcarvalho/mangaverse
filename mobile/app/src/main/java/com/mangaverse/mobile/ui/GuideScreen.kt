package com.mangaverse.mobile.ui

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Guarda se o guia já foi visto (ele abre sozinho só na primeira vez). */
object GuidePrefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("theme", Context.MODE_PRIVATE)
    fun seen(ctx: Context) = prefs(ctx).getBoolean("guide_seen", false)
    fun markSeen(ctx: Context) = prefs(ctx).edit().putBoolean("guide_seen", true).apply()
}

private class GuidePage(
    val title: String,
    val text: String,
    val tips: List<String>,
    val mock: @Composable () -> Unit,
)

private val pages = listOf(
    GuidePage(
        "Bem-vindo ao MangaVerse",
        "Leia mangás, manhwas e HQs direto dos sites, usando as extensões do Tachiyomi/Mihon. Tudo fica no celular: " +
            "biblioteca, progresso, histórico e downloads.",
        listOf("Arraste para o lado para ver como o app funciona.", "Dá para rever este guia em Início → ⚙ Ajustes → Guia do app."),
    ) { WelcomeArt() },
    GuidePage(
        "1. Instale as fontes",
        "O conteúdo vem das extensões. Sem nenhuma instalada, o Início fica vazio.",
        listOf(
            "Abra a aba Explorar e toque no ícone de peça (Extensões).",
            "Em Disponíveis, instale as fontes que você usa: Manga Livre, Mugiwaras, MangaDex…",
            "Os idiomas mostrados e os repositórios ficam no ícone de ajustes das Extensões.",
        ),
    ) { ExtensionsMock() },
    GuidePage(
        "2. Início",
        "O catálogo da fonte principal: continue lendo, Em alta, Lançamentos, Categorias e Populares.",
        listOf(
            "Toque no nome da fonte, embaixo de \"MangaVerse\", para trocar o catálogo.",
            "Puxe a tela para baixo para atualizar.",
            "\"Ver tudo\" abre a lista completa com rolagem infinita.",
        ),
    ) { HomeMock() },
    GuidePage(
        "3. Pesquisar",
        "Procura o título em todas as fontes instaladas ao mesmo tempo (ou só nas que você escolher).",
        listOf("As pesquisas recentes ficam salvas.", "Os atalhos de categorias levam direto aos gêneros."),
    ) { SearchMock() },
    GuidePage(
        "4. Página do título",
        "Detalhes, capítulos e downloads de cada obra.",
        listOf(
            "Toque na capa para vê-la em tela cheia (pinça ou toque duplo para zoom).",
            "Digite o número na busca de capítulos para achar um capítulo direto.",
            "Segure um capítulo para selecionar vários: marcar como lido, baixar ou apagar.",
            "O menu ⋮ baixa os próximos 5 ou todos os não lidos.",
        ),
    ) { MangaMock() },
    GuidePage(
        "5. Leitor",
        "Toque nas bordas para virar a página e no centro para mostrar os controles.",
        listOf(
            "Modos: rolagem contínua (webtoon), esquerda → direita, direita → esquerda e vertical.",
            "Toque duplo ou pinça para zoom. As teclas de volume também viram a página.",
            "O ícone de lista, na barra de baixo, pula para qualquer capítulo.",
        ),
    ) { ReaderMock() },
    GuidePage(
        "6. Biblioteca e Histórico",
        "Toque em \"Adicionar\" num título para levá-lo à Biblioteca. O número na capa é de capítulos não lidos.",
        listOf(
            "Na Biblioteca dá para filtrar, ordenar e procurar capítulos novos de todos de uma vez.",
            "O Histórico mostra a obra que você está lendo e o último capítulo de cada título.",
            "Os capítulos baixados abrem sem internet.",
        ),
    ) { LibraryMock() },
    GuidePage(
        "7. Deixe com a sua cara",
        "Escolha a cor do tema agora. Ela e o tom do fundo também mudam em Ajustes → Aparência.",
        emptyList(),
    ) { ThemePicker() },
)

@Composable
fun GuideScreen(onDone: () -> Unit) {
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages.lastIndex

    Column(Modifier.fillMaxSize().background(Canvas).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Guia do app", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(onDone) { Text(if (last) "Fechar" else "Pular", color = Muted) }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { i ->
            val page = pages[i]
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { page.mock() }
                Text(page.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(page.text, color = Color(0xFFD4D4D8), fontSize = 15.sp, textAlign = TextAlign.Center)
                if (page.tips.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        page.tips.forEach { tip ->
                            Row {
                                Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(AccentLight))
                                Text(tip, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(pages.size) { i ->
                    val color by animateColorAsState(if (i == pager.currentPage) AccentLight else Line, label = "dot")
                    Box(
                        Modifier.height(8.dp).width(if (i == pager.currentPage) 20.dp else 8.dp).clip(CircleShape).background(color)
                            .clickable { scope.launch { pager.animateScrollToPage(i) } },
                    )
                }
            }
            Button({ if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) {
                Text(if (last) "Começar" else "Próximo")
            }
        }
    }
}

// ---------- Maquetes das telas ----------

/** Contorno pulsante que aponta onde tocar. */
@Composable
private fun Modifier.spotlight(shape: RoundedCornerShape = RoundedCornerShape(6.dp)): Modifier {
    val t = rememberInfiniteTransition(label = "spot")
    val a by t.animateFloat(.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    return this.border(BorderStroke(2.dp, AccentLight.copy(alpha = a)), shape).background(Accent.copy(alpha = .18f * a), shape)
}

/** Celular desenhado: barra de cima, conteúdo e barra de abas (com a aba [tab] destacada; null = sem abas). */
@Composable
private fun Phone(tab: Int? = null, highlightTab: Boolean = false, top: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.width(210.dp).height(340.dp).clip(RoundedCornerShape(24.dp)).background(Surface1)
            .border(3.dp, Line, RoundedCornerShape(24.dp)).padding(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 26.dp).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, content = top)
        Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Canvas).padding(6.dp), content = content)
        if (tab != null) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(Icons.Default.Home, Icons.Default.Search, Icons.Default.LocalLibrary, Icons.Default.History, Icons.Default.Explore).forEachIndexed { i, icon ->
                    val selected = i == tab
                    Box(
                        (if (selected && highlightTab) Modifier.spotlight(RoundedCornerShape(50)) else Modifier)
                            .clip(RoundedCornerShape(50)).background(if (selected) Accent.copy(alpha = .35f) else Color.Transparent)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) { Icon(icon, null, Modifier.size(16.dp), tint = if (selected) Color.White else Muted) }
                }
            }
        }
    }
}

@Composable
private fun Bar(width: Dp, height: Dp = 6.dp, color: Color = Line, modifier: Modifier = Modifier) =
    Box(modifier.width(width).height(height).clip(RoundedCornerShape(3.dp)).background(color))

@Composable
private fun MiniCover(modifier: Modifier = Modifier, hue: Int = 0, badge: String? = null) {
    val colors = listOf(Accent, AccentLight, Pink, Color(0xFF38BDF8), Color(0xFF34D399))
    Box(
        modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(4.dp))
            .background(Brush.verticalGradient(listOf(colors[hue % colors.size].copy(alpha = .75f), Surface2))),
    ) {
        if (badge != null) Text(
            badge, fontSize = 7.sp, color = Color.White, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).clip(RoundedCornerShape(3.dp)).background(Accent).padding(horizontal = 3.dp),
        )
    }
}

@Composable
private fun TopIcon(icon: ImageVector, highlight: Boolean = false) {
    Box((if (highlight) Modifier.spotlight(RoundedCornerShape(50)) else Modifier).padding(3.dp)) {
        Icon(icon, null, Modifier.size(14.dp), tint = if (highlight) Color.White else Muted)
    }
}

@Composable
private fun WelcomeArt() {
    Box(
        Modifier.size(150.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Accent, AccentLight, Pink))),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(72.dp), tint = Color.White) }
}

@Composable
private fun ExtensionsMock() {
    Phone(tab = 4, highlightTab = true, top = {
        Text("Extensões", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        TopIcon(Icons.Default.Extension, highlight = true)
    }) {
        Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Instaladas", fontSize = 8.sp, color = Muted)
            Text("Disponíveis", fontSize = 8.sp, color = AccentLight, fontWeight = FontWeight.Bold)
        }
        listOf("Manga Livre", "Mugiwaras", "MangaDex", "HQ Now!", "Ler Manga").forEachIndexed { i, name ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).background(Surface2))
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Text(name, fontSize = 9.sp)
                    Bar(30.dp, 4.dp)
                }
                Text(
                    "Instalar", fontSize = 7.sp, color = Color.White,
                    modifier = (if (i == 0) Modifier.spotlight() else Modifier).clip(RoundedCornerShape(6.dp)).background(Accent)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun HomeMock() {
    Phone(tab = 0, top = {
        Column(Modifier.weight(1f)) {
            Text("MangaVerse", fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("Catálogo: Manga Livre ▾", fontSize = 7.sp, color = Muted, modifier = Modifier.spotlight().padding(horizontal = 2.dp))
        }
        TopIcon(Icons.Default.Search)
        TopIcon(Icons.Default.Settings)
    }) {
        Box(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)).background(Surface2))
        listOf("Continue lendo", "Em alta", "Lançamentos").forEachIndexed { s, title ->
            Text(title, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 3.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(6) { MiniCover(Modifier.weight(1f), hue = s + it) } }
        }
    }
}

@Composable
private fun SearchMock() {
    Phone(tab = 1, highlightTab = true, top = { Text("Pesquisar", fontSize = 10.sp, fontWeight = FontWeight.Bold) }) {
        Row(
            Modifier.fillMaxWidth().height(20.dp).spotlight(RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(Surface2).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Search, null, Modifier.size(10.dp), tint = Muted)
            Text(" one piece", fontSize = 8.sp)
        }
        listOf("Manga Livre", "MangaDex", "Mugiwaras").forEachIndexed { s, src ->
            Text(src, fontSize = 8.sp, color = AccentLight, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 3.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(6) { MiniCover(Modifier.weight(1f), hue = s * 2 + it) } }
        }
    }
}

@Composable
private fun MangaMock() {
    Phone(top = {
        Text("One Piece", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        TopIcon(Icons.Default.Download)
        TopIcon(Icons.Default.MoreVert)
    }) {
        Row {
            Box(Modifier.width(52.dp).spotlight()) {
                MiniCover(Modifier.fillMaxWidth().padding(2.dp))
                Icon(Icons.Default.ZoomIn, null, Modifier.align(Alignment.BottomEnd).padding(4.dp).size(10.dp), tint = Color.White)
            }
            Column(Modifier.padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Bar(70.dp, 7.dp, Color(0xFFE4E4E7))
                Bar(50.dp, 5.dp)
                Bar(40.dp, 5.dp, AccentLight)
            }
        }
        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.weight(1f).height(16.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, Line, RoundedCornerShape(8.dp)), Arrangement.Center, Alignment.CenterVertically) {
                Icon(Icons.Default.Favorite, null, Modifier.size(8.dp), tint = Pink)
                Text(" Adicionar", fontSize = 7.sp)
            }
            Box(Modifier.weight(1.3f).height(16.dp).clip(RoundedCornerShape(8.dp)).background(Accent), contentAlignment = Alignment.Center) {
                Text("Continuar · Cap. 1105", fontSize = 7.sp, color = Color.White)
            }
        }
        Row(
            Modifier.fillMaxWidth().height(18.dp).spotlight(RoundedCornerShape(6.dp)).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Search, null, Modifier.size(10.dp), tint = Muted)
            Text(" 1100", fontSize = 8.sp)
        }
        listOf("Capítulo 1100", "Capítulo 1101", "Capítulo 1102", "Capítulo 1103").forEachIndexed { i, c ->
            Row(Modifier.fillMaxWidth().padding(top = 5.dp).alpha(if (i == 0) .5f else 1f), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c, fontSize = 8.sp)
                    Bar(36.dp, 3.dp)
                }
                Icon(if (i == 0) Icons.Default.Check else Icons.Default.Download, null, Modifier.size(10.dp), tint = if (i == 0) AccentLight else Muted)
            }
        }
    }
}

@Composable
private fun ReaderMock() {
    Phone {
        Box(Modifier.fillMaxSize()) {
            // página
            Column(Modifier.fillMaxSize().padding(10.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFFE4E4E7)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) { repeat(2 - it % 2) { Box(Modifier.weight(1f).fillMaxHeight().border(1.dp, Color(0xFF52525B))) } } }
            }
            Row(Modifier.fillMaxSize()) {
                Zone("Anterior")
                Zone("Menu", 1.2f)
                Zone("Próxima")
            }
        }
    }
}

@Composable
private fun RowScope.Zone(label: String, weight: Float = 1f) {
    Box(Modifier.weight(weight).fillMaxHeight().padding(2.dp).spotlight(), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 8.sp, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 4.dp, vertical = 2.dp))
    }
}

@Composable
private fun LibraryMock() {
    Phone(tab = 2, highlightTab = true, top = {
        Text("Biblioteca", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        TopIcon(Icons.Default.Search)
    }) {
        val badges = listOf("3", null, "12", "1", null, "5", null, "2", null)
        repeat(3) { row ->
            Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { col ->
                    val i = row * 3 + col
                    Column(Modifier.weight(1f)) {
                        MiniCover(Modifier.fillMaxWidth(), hue = i, badge = badges[i])
                        Bar(40.dp, 4.dp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePicker() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Accent, AccentLight))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.Palette, null, Modifier.size(40.dp), tint = Color.White) }
        Spacer(Modifier.height(16.dp))
        AccentSwatches()
    }
}

/** Bolinhas das cores de destaque; tocar troca o tema na hora. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccentSwatches(modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AccentColor.entries.forEach { c ->
            val selected = AppTheme.accent == c
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp)) {
                Swatch(c.main, c.light, selected) { AppTheme.updateAccent(c) }
                Text(c.label, fontSize = 11.sp, color = if (selected) Color.White else Muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun Swatch(main: Color, light: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape)
            .border(if (selected) 3.dp else 0.dp, if (selected) Color.White else Color.Transparent, CircleShape)
            .clickable(onClick = onClick).padding(if (selected) 5.dp else 0.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(main, light))),
        contentAlignment = Alignment.Center,
    ) { if (selected) Icon(Icons.Default.Check, "Selecionada", Modifier.size(18.dp), tint = Color.White) }
}
