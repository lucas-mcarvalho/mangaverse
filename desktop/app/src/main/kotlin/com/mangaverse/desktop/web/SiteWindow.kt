package com.mangaverse.desktop.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.mobile.app
import com.mangaverse.mobile.ui.AccentLight
import com.mangaverse.mobile.ui.LocalNav
import com.mangaverse.mobile.ui.Muted
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SiteWindowState {
    var open by mutableStateOf(true)
        internal set
    /** a janela já fechou e o app está copiando os cookies do site */
    var saving by mutableStateOf(false)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    internal var tick by mutableIntStateOf(0)
    internal var window: Browser.Window? = null
    val browser get() = Browser.name
    val reopen: () -> Unit = { error = null; open = true; tick++ }

    /** Fecha a janela e espera os cookies do site entrarem no app. */
    suspend fun finish() {
        window?.requestClose()
        snapshotFlow { open }.first { !it }
    }
}

/** Abre [url] no navegador do Windows e acompanha o título da página; ao sair desta tela, a janela fecha junto. */
@Composable
fun rememberSiteWindow(url: String, agent: String?, onTitle: (String) -> Unit): SiteWindowState {
    val app = LocalContext.current.app
    val state = remember(url) { SiteWindowState() }
    val changed by rememberUpdatedState(onTitle)
    LaunchedEffect(url, state.tick) {
        var window: Browser.Window? = null
        try {
            window = withContext(Dispatchers.IO + NonCancellable) { Browser.open(url, agent, app.home) }
            state.window = window
            window.run { withContext(Dispatchers.Main) { changed(it) } }
            state.saving = true
            withContext(Dispatchers.IO) { window.finish() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.error = e.message ?: e.javaClass.simpleName
        } finally {
            // saiu da tela com a janela aberta: fecha e guarda os cookies sem prender a interface
            window?.let { w -> app.scope.launch(Dispatchers.IO) { w.finish() } }
            state.window = null
            state.saving = false
            state.open = false
        }
    }
    return state
}

/** Página de um site para resolver a verificação dele. Os cookies que o site der passam a valer para a extensão. */
@Composable
fun WebViewScreen(url: String, sourceId: Long) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val source = remember(sourceId) { app.extensions.source(sourceId) as? HttpSource }
    val window = rememberSiteWindow(url, source?.headers?.get("User-Agent")) { }
    var wasOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // fechou a janela do site: volta sozinho para onde estava, que tenta de novo
    LaunchedEffect(window.open) { if (window.open) wasOpen = true else if (wasOpen && window.error == null) nav.back() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(source?.name ?: "Site", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            if (window.open) CircularProgressIndicator(color = AccentLight)
            Text(
                window.error ?: if (window.saving) "Guardando a sessão do site…" else "O site abriu numa janela do ${window.browser}. Se ele pedir uma verificação, faça por lá. Depois feche a janela, ou clique em Pronto, para voltar.",
                color = Muted, textAlign = TextAlign.Center,
            )
            if (window.error != null) Button(window.reopen) { Text("Abrir de novo") } else Button({ scope.launch { window.finish() } }, enabled = !window.saving) { Text("Pronto") }
            if (window.error != null) TextButton({ nav.back() }) { Text("Voltar") }
        }
    }
}
