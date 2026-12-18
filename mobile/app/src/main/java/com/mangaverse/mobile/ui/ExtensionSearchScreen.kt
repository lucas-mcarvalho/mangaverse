package com.mangaverse.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.SourceHunter
import com.mangaverse.mobile.ext.ExtensionManager
import kotlinx.coroutines.launch

private val Green = Color(0xFF6EE7B7)
private val Amber = Color(0xFFFCD34D)
private val Red = Color(0xFFF87171)

private val LIMITS = listOf(30 to "30 extensões", 60 to "60", 0 to "Todas (demora)")

/**
 * Buscar em todas as extensões: digita um nome, o app procura nas fontes instaladas e testa as extensões ainda não
 * instaladas, e mostra as que têm o título da melhor para a pior. Nada fica instalado: o usuário toca em "Instalar".
 */
@Composable
fun ExtensionSearchScreen(initial: String) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val state by app.hunter.search.collectAsState()
    val hunt by app.hunter.state.collectAsState()
    val installed by app.extensions.installed.collectAsState()
    var text by rememberSaveable { mutableStateOf(initial.ifBlank { state?.query.orEmpty() }) }
    var limit by rememberSaveable { mutableStateOf(30) }
    var installing by remember { mutableStateOf<String?>(null) }
    val running = state?.running == true
    val huntRunning = hunt?.running == true

    fun submit() {
        if (text.trim().length >= 2 && !running && !huntRunning) app.hunter.startSearch(text, limit)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                title = { Text("Buscar em todas as extensões", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas),
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "form") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Procura o título nas fontes instaladas e testa as extensões ainda não instaladas, nos seus idiomas. " +
                            "Cada fonte que tem a obra ganha uma nota com um teste real de leitura. Nada fica instalado: escolha a melhor e toque em Instalar.",
                        color = Muted, fontSize = 13.sp,
                    )
                    OutlinedTextField(
                        text, { text = it }, singleLine = true, enabled = !running,
                        placeholder = { Text("Ex.: Solo Leveling, Berserk…") },
                        trailingIcon = { if (text.isNotEmpty() && !running) IconButton({ text = "" }) { Icon(Icons.Default.Close, "Limpar") } },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LIMITS, key = { it.first }) { (value, label) -> Pill(label, limit == value) { if (!running) limit = value } }
                    }
                    when {
                        running -> OutlinedButton({ app.hunter.cancelSearch() }) { Text("Cancelar") }
                        huntRunning -> Text("Há uma caçada de fontes em andamento. Espere ela terminar.", color = Amber, fontSize = 13.sp)
                        else -> Button(::submit, enabled = text.trim().length >= 2, colors = ButtonDefaults.buttonColors(contentColor = Color.White, containerColor = Accent)) {
                            Icon(Icons.Default.TravelExplore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Buscar")
                        }
                    }
                    state?.let { SearchProgress(it) }
                }
            }
            val results = state?.results.orEmpty()
            if (state != null && results.isEmpty()) item(key = "empty") {
                Text(
                    if (running) "As fontes que têm o título aparecem aqui conforme são testadas."
                    else "Nenhuma extensão tem esse título. Tente outro nome (ou em inglês/japonês), ou teste mais extensões.",
                    color = Muted, fontSize = 14.sp,
                )
            }
            items(results, key = { "${it.sourceId}|${it.manga.url}" }) { r ->
                val nowInstalled = installed.any { e -> e.sources.any { it.id == r.sourceId } }
                ResultCard(
                    r, position = results.indexOf(r) + 1, installedNow = nowInstalled, installing = installing == r.pkg,
                    busy = installing != null,
                    onOpen = { openRemote(app, nav, r.sourceId, r.manga, scope) },
                    onInstall = {
                        val pkg = r.pkg ?: return@ResultCard
                        installing = pkg
                        scope.launch {
                            try {
                                app.hunter.installFromSearch(pkg)
                                snackbar.showSnackbar("${r.extensionName} instalada. Toque em Abrir para ler.")
                            } catch (t: Throwable) {
                                if (t is kotlinx.coroutines.CancellationException) throw t
                                snackbar.showSnackbar("Não foi possível instalar: ${t.friendly()}")
                            } finally {
                                installing = null
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchProgress(s: SourceHunter.SearchState) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface2).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val status = when {
            s.running -> "Procurando “${s.query}”"
            s.error != null -> "Falhou: ${s.error}"
            s.cancelled -> "Cancelada: “${s.query}”"
            else -> "Concluída: “${s.query}”"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (s.running) {
                CircularProgressIndicator(Modifier.size(14.dp), color = AccentLight, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(status, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (s.total > 0) Text("${s.done} de ${s.total}", color = Muted, fontSize = 12.sp)
        }
        if (s.running) {
            LinearProgressIndicator(
                progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f },
                color = AccentLight, modifier = Modifier.fillMaxWidth(),
            )
            s.current?.let { Text("Testando $it", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        s.log.takeLast(5).asReversed().forEach {
            Text(it, color = Muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ResultCard(
    r: SourceHunter.Found, position: Int, installedNow: Boolean, installing: Boolean, busy: Boolean,
    onOpen: () -> Unit, onInstall: () -> Unit,
) {
    val tone = when {
        !r.pageTestOk || r.score.total < SourceHunter.MIN_SCORE -> Red
        r.score.total >= 70 -> Green
        else -> Amber
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface2).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Cover(r.sourceId, r.manga.thumbnail_url, Modifier.width(72.dp).height(104.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("$position. ${r.extensionName}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        ExtensionManager.langName(r.lang) + if (r.sourceName != r.extensionName) " · ${r.sourceName}" else "",
                        color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(r.manga.title, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(tone.copy(alpha = .15f)).padding(horizontal = 9.dp, vertical = 3.dp)) {
                    Text("${r.score.total}", color = tone, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
            Text(
                listOfNotNull(
                    "${r.chapterCount} cap.",
                    r.lastChapter?.let { "último ${if (it % 1f == 0f) it.toInt().toString() else it.toString()}" },
                    r.lastUpdate?.let { ago(it) },
                    if (!r.exact) "nome parecido" else null,
                ).joinToString(" · "),
                color = Muted, fontSize = 12.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (r.pageTestOk) Icons.Default.CheckCircle else Icons.Default.ErrorOutline, null,
                    tint = if (r.pageTestOk) Green else Red, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (r.pageTestOk) "Leitura funcionando" else (r.pageTestError ?: "Leitura falhou"), fontSize = 12.sp,
                    color = if (r.pageTestOk) Green else Red, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    installedNow -> Button(onOpen, colors = ButtonDefaults.buttonColors(contentColor = Color.White, containerColor = if (r.pageTestOk) Accent else Surface1)) { Text("Abrir") }
                    r.pkg != null -> Button(onInstall, enabled = !busy, colors = ButtonDefaults.buttonColors(contentColor = Color.White, containerColor = if (r.pageTestOk) Accent else Surface1)) {
                        if (installing) {
                            CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Instalar")
                    }
                }
                Text(if (r.wasInstalled) "Já instalada" else if (installedNow) "Instalada agora" else "Não instalada", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

private fun ago(millis: Long): String {
    val days = (System.currentTimeMillis() - millis) / (24L * 60 * 60 * 1000)
    return when {
        days < 1 -> "hoje"
        days < 30 -> "há $days d"
        days < 365 -> "há ${days / 30} mês(es)"
        else -> "há ${days / 365} ano(s)"
    }
}
