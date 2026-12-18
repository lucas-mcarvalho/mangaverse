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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.SourceEval
import com.mangaverse.mobile.data.SourceHunter
import com.mangaverse.mobile.data.refreshManga
import com.mangaverse.mobile.ext.ExtensionManager
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.launch

private val Green = Color(0xFF6EE7B7)
private val Amber = Color(0xFFFCD34D)
private val Red = Color(0xFFF87171)

/**
 * "Caçar a melhor fonte": progresso ao vivo, cancelar e o ranking das fontes do título com a nota de cada uma.
 * Nada é trocado sozinho: "Usar esta fonte" migra o título (com os capítulos lidos) para a fonte escolhida.
 */
@Composable
fun SourceHuntScreen(mangaId: Long) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val manga = rememberQuery(mangaId) { app.db.getManga(mangaId) }
    val ranking = rememberQuery(mangaId) { app.db.evaluations(mangaId) }.orEmpty()
    val inLibrary = rememberQuery(mangaId) { app.db.sourcesInLibrary() }.orEmpty()
    val installed by app.extensions.installed.collectAsState()
    val hunt by app.hunter.state.collectAsState()
    val state = hunt?.takeIf { it.mangaId == mangaId }
    val extSearch by app.hunter.search.collectAsState()
    val busyElsewhere = hunt?.running == true && hunt?.mangaId != mangaId || extSearch?.running == true
    var migrating by remember { mutableStateOf<SourceEval?>(null) }
    var confirmUse by remember { mutableStateOf<SourceEval?>(null) }

    fun use(e: SourceEval) {
        val m = manga ?: return
        migrating = e
        scope.launch {
            try {
                val target = app.db.networkToLocal(e.sourceId, SManga.create().also { it.url = e.url; it.title = e.title })
                refreshManga(app, target, fetchDetails = true)
                app.db.migrateProgress(m.id, target.id)
                nav.replaceManga(target.id)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                snackbar.showSnackbar("Não foi possível trocar a fonte: ${t.friendly()}")
            } finally {
                migrating = null
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                title = { Text("Caçar a melhor fonte", maxLines = 1) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas),
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "intro") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    manga?.let { Text(it.title, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    Text(
                        "Procura o título nas fontes instaladas e testa até ${SourceHunter.MAX_CANDIDATES} extensões ainda não instaladas, " +
                            "nos seus idiomas. Cada fonte ganha uma nota com um teste real de leitura. As boas ficam instaladas para você escolher; as outras são removidas.",
                        color = Muted, fontSize = 13.sp,
                    )
                    when {
                        state?.running == true -> OutlinedButton({ app.hunter.cancel() }) { Text("Cancelar") }
                        busyElsewhere -> Text(if (extSearch?.running == true) "Há uma busca em todas as extensões em andamento. Espere ela terminar." else "Há uma caçada em andamento em outro título. Espere ela terminar.", color = Amber, fontSize = 13.sp)
                        else -> Button(
                            { manga?.let { app.hunter.start(it) } }, enabled = manga != null,
                            colors = ButtonDefaults.buttonColors(contentColor = Color.White, containerColor = Accent),
                        ) { Text(if (state != null || ranking.isNotEmpty()) "Caçar de novo" else "Começar a caçada") }
                    }
                    state?.let { s -> HuntProgress(s) }
                }
            }
            item(key = "ranking-title") { Text("Ranking", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp)) }
            if (ranking.isEmpty()) item(key = "empty") {
                Text(
                    if (state?.running == true) "As fontes aparecem aqui conforme são testadas." else "Nenhuma fonte avaliada ainda.",
                    color = Muted, fontSize = 14.sp,
                )
            }
            items(ranking, key = { "${it.sourceId}|${it.url}" }) { e ->
                val m = manga
                val current = m != null && e.sourceId == m.source && e.url == m.url
                val available = installed.any { ext -> ext.sources.any { it.id == e.sourceId } }
                val pkgSources = installed.firstOrNull { it.pkg == e.pkg }?.sources?.map { it.id }.orEmpty()
                val canUninstall = !e.pageTestOk && e.pkg != null && available && !current && pkgSources.none { it in inLibrary }
                RankingCard(
                    e, current = current, available = available, canUninstall = canUninstall,
                    busy = migrating != null, migrating = migrating == e,
                    onUse = { confirmUse = e },
                    onUninstall = { e.pkg?.let { app.extensions.uninstall(it) } },
                )
            }
        }
    }

    confirmUse?.let { e ->
        AlertDialog(
            onDismissRequest = { confirmUse = null },
            title = { Text("Usar ${e.sourceName}?") },
            text = {
                Text(
                    "O título passa a ser lido de ${e.sourceName} e entra na biblioteca no lugar do atual. " +
                        "Os capítulos lidos são copiados pelo número. Os downloads da fonte antiga continuam no aparelho.",
                )
            },
            confirmButton = { TextButton({ confirmUse = null; use(e) }) { Text("Usar esta fonte") } },
            dismissButton = { TextButton({ confirmUse = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun HuntProgress(s: SourceHunter.State) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface2).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val status = when {
            s.running -> "Caçando"
            s.error != null -> "Falhou: ${s.error}"
            s.cancelled -> "Cancelada"
            else -> "Concluída"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (s.running) CircularProgressIndicator(Modifier.size(14.dp), color = AccentLight, strokeWidth = 2.dp)
            if (s.running) Spacer(Modifier.width(8.dp))
            Text(status, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (s.total > 0) Text("${s.done} de ${s.total}", color = Muted, fontSize = 12.sp)
        }
        if (s.running) {
            LinearProgressIndicator(
                progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f },
                color = AccentLight, modifier = Modifier.fillMaxWidth(),
            )
            s.current?.let { Text("Testando $it", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        s.log.takeLast(6).asReversed().forEach {
            Text(it, color = Muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RankingCard(
    e: SourceEval, current: Boolean, available: Boolean, canUninstall: Boolean, busy: Boolean, migrating: Boolean,
    onUse: () -> Unit, onUninstall: () -> Unit,
) {
    val tone = when {
        !e.pageTestOk || e.score < SourceHunter.MIN_SCORE -> Red
        e.score >= 70 -> Green
        else -> Amber
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface2).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(e.sourceName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(e.lang?.let { ExtensionManager.langName(it) }, e.title).joinToString(" · "),
                    color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(tone.copy(alpha = .15f)).padding(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("${e.score}", color = tone, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Stat("Capítulos", "${e.chapterCount}")
            Stat("Último", e.lastChapter?.let { formatNumber(it) } ?: "—")
            Stat("Atualizado", e.lastUpdate?.let { ago(it) } ?: "—")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (e.pageTestOk) Icons.Default.CheckCircle else Icons.Default.ErrorOutline, null,
                tint = if (e.pageTestOk) Green else Red, modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(if (e.pageTestOk) "Leitura funcionando" else (e.pageTestError ?: "Leitura falhou"), fontSize = 13.sp,
                color = if (e.pageTestOk) Green else Red)
        }
        Text(
            "Cobertura ${e.coverage}/40 · Atualização ${e.freshness}/20 · Leitura ${e.pageTest}/15 · Idioma ${e.language}/15 · " +
                "Velocidade ${e.latency}/10" + (e.latencyMs?.let { " (${"%.1f".format(it / 1000f)} s)" } ?: ""),
            color = Muted, fontSize = 11.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                current -> Text("Em uso", color = Green, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                !available -> Text("Extensão removida", color = Muted, fontSize = 13.sp)
                else -> Button(
                    onUse, enabled = !busy,
                    colors = ButtonDefaults.buttonColors(contentColor = Color.White, containerColor = if (e.pageTestOk) Accent else Surface1),
                ) {
                    if (migrating) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Usar esta fonte")
                }
            }
            if (canUninstall) TextButton(onUninstall) { Text("Desinstalar", color = Red) }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(label, color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(1.dp))
        Text(value, fontSize = 13.sp)
    }
}

private fun formatNumber(n: Float): String = if (n % 1f == 0f) n.toInt().toString() else n.toString()

/** "há 3 d", "há 2 meses"... */
private fun ago(millis: Long): String {
    val days = (System.currentTimeMillis() - millis) / (24L * 60 * 60 * 1000)
    return when {
        days < 1 -> "hoje"
        days < 30 -> "há $days d"
        days < 365 -> "há ${days / 30} mês(es)"
        else -> "há ${days / 365} ano(s)"
    }
}
