package com.mangaverse.mobile.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.desktop.web.rememberSiteWindow
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.Chapter
import com.mangaverse.mobile.data.readingOrder
import com.mangaverse.mobile.ui.AccentLight
import com.mangaverse.mobile.ui.Canvas
import com.mangaverse.mobile.ui.LocalNav
import com.mangaverse.mobile.ui.Muted
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.launch

private val CHAPTER_IN_TITLE = Regex("""(?:cap[ií]tulo|cap|chapter|ch|epis[oó]dio|ep)\b\.?\s*#?\s*(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)

/** Número do capítulo no título de uma página ("One Piece — Capítulo 1203: …" → 1203), ou `null`. */
internal fun chapterNumberIn(title: String): Float? = CHAPTER_IN_TITLE.find(title)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()

/**
 * Lê o capítulo na página do próprio site, para as fontes que não entregam as páginas ao app. No PC o site abre numa janela
 * do navegador do Windows; esta tela acompanha o capítulo, a troca e o histórico. [onFalseBlocker] só serve no celular.
 */
@Composable
fun SiteReader(check: SiteCheckException, onBack: () -> Unit, onReopen: (Long) -> Unit, openChapter: (Long) -> Unit, onChapterShown: (Long) -> Unit, @Suppress("UNUSED_PARAMETER") onFalseBlocker: (() -> Unit)? = null) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val source = remember { app.extensions.source(check.manga.source) as? HttpSource }

    var chapter by remember { mutableStateOf(check.chapter) }
    var read by remember { mutableStateOf(check.chapter.read) }
    var ordered by remember { mutableStateOf<List<Chapter>>(emptyList()) }
    var chapterList by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ordered = readingOrder(app.db.chapters(check.manga.id)) }
    val index = ordered.indexOfFirst { it.id == chapter.id }
    val prev = if (index > 0) ordered[index - 1] else null
    val next = if (index >= 0) ordered.getOrNull(index + 1) else null

    fun setRead(value: Boolean) {
        read = value
        val id = chapter.id
        app.scope.launch { app.db.markRead(listOf(id), value) }
    }
    /** Entra no histórico, sem mexer na página guardada por uma leitura no app. */
    fun shown(c: Chapter) {
        onChapterShown(c.id)
        app.scope.launch { app.db.saveProgress(c.id, c.lastPage, c.pageCount, false) }
    }
    LaunchedEffect(Unit) { shown(check.chapter) }

    val window = rememberSiteWindow(check.url, source?.headers?.get("User-Agent")) { title ->
        // o site trocou de capítulo pelos botões dele: o número no título da janela diz para qual; o histórico acompanha
        val number = chapterNumberIn(title)
        val c = if (number == null || number == chapter.number) null else ordered.filter { it.number == number }.let { l -> l.firstOrNull { it.scanlator == chapter.scanlator } ?: l.firstOrNull() }
        if (c != null) {
            chapter = c
            read = c.read
            scope.launch { app.db.getChapter(c.id)?.let { if (chapter.id == it.id) read = it.read } }
            shown(c)
        }
    }

    Box(Modifier.fillMaxSize().background(Canvas)) {
        IconButton(onBack, Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Color.White) }
        Column(
            Modifier.align(Alignment.Center).widthIn(max = 560.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(check.manga.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center)
            Text(chapter.name, color = AccentLight, textAlign = TextAlign.Center)
            Text(
                window.error ?: if (window.saving) "Guardando a sessão do site…" else if (window.open) {
                    "${check.sourceName} só mostra este capítulo na página do site, que está aberta na janela do ${window.browser}, com os anúncios e a verificação dele. " +
                        "O histórico acompanha a leitura por lá."
                } else "${check.sourceName} só mostra este capítulo na página do site. A janela foi fechada.",
                color = Muted, textAlign = TextAlign.Center,
            )
            if (!window.open) Button(window.reopen) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                Text("  Abrir a página do capítulo")
            }
            TextButton({ setRead(!read) }) {
                Icon(if (read) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null, tint = if (read) AccentLight else Color.White, modifier = Modifier.size(20.dp))
                Text(if (read) "  Lido" else "  Marcar como lido", color = Color.White)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ prev?.let { openChapter(it.id) } }, enabled = prev != null) { Icon(Icons.Default.SkipPrevious, null); Text(" Anterior") }
                IconButton({ chapterList = true }) { Icon(Icons.AutoMirrored.Filled.List, "Todos os capítulos", tint = Color.White) }
                TextButton({ next?.let { openChapter(it.id) } }, enabled = next != null) { Text("Próximo "); Icon(Icons.Default.SkipNext, null) }
            }
            Row {
                TextButton({ scope.launch { window.finish(); onReopen(chapter.id) } }, enabled = !window.saving) { Text("Tentar de novo no leitor do app") }
                TextButton({ nav.sourceHunt(check.manga.id) }) { Text("Procurar outra fonte") }
            }
        }
    }

    if (chapterList) ChapterListSheet(check.manga, chapter.id, onClose = { chapterList = false }) { id -> chapterList = false; if (id != chapter.id) openChapter(id) }
}
