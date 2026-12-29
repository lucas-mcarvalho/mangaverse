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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.withContext

class SiteWindowState {
    var open by mutableStateOf(true)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    internal var tick by mutableIntStateOf(0)
    val browser get() = Browser.name
    val reopen: () -> Unit = { error = null; open = true; tick++ }
}

/** Abre [url] no navegador do Windows e acompanha o endereço; ao sair desta tela, a janela fecha junto. */
@Composable
fun rememberSiteWindow(url: String, agent: String?, onUrl: (String) -> Unit): SiteWindowState {
    val app = LocalContext.current.app
    val state = remember(url) { SiteWindowState() }
    val changed by rememberUpdatedState(onUrl)
    LaunchedEffect(url, state.tick) {
        var window: Browser.Window? = null
        try {
            window = withContext(Dispatchers.IO) { Browser.open(url, agent, app.home) }
            var last = ""
            window.run { w -> if (w.url != last) { last = w.url; withContext(Dispatchers.Main) { changed(last) } } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.error = e.message ?: e.javaClass.simpleName
        } finally {
            state.open = false
            window?.close()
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
    // fechou a janela do site: volta sozinho para onde estava, que tenta de novo
    LaunchedEffect(window.open) { if (window.open) wasOpen = true else if (wasOpen && window.error == null) nav.back() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(source?.name ?: "Site", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            if (window.open) CircularProgressIndicator(color = AccentLight)
            Text(
                window.error ?: "O site abriu numa janela do ${window.browser}. Se ele pedir uma verificação, faça por lá. Depois feche a janela, ou clique em Pronto, para voltar.",
                color = Muted, textAlign = TextAlign.Center,
            )
            if (window.error != null) Button(window.reopen) { Text("Abrir de novo") } else Button({ nav.back() }) { Text("Pronto") }
            if (window.error != null) TextButton({ nav.back() }) { Text("Voltar") }
        }
    }
}
