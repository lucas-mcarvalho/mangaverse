package com.mangaverse.mobile.reader

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mangaverse.mobile.App
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.Chapter
import com.mangaverse.mobile.data.readingOrder
import com.mangaverse.mobile.ui.AccentLight
import com.mangaverse.mobile.ui.Canvas
import com.mangaverse.mobile.ui.ErrorBox
import com.mangaverse.mobile.ui.LocalNav
import com.mangaverse.mobile.ui.Muted
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Caminho da página de um capítulo, sem domínio, barra final, parâmetros nem âncora: reconhece o mesmo capítulo em outro endereço do site. */
internal fun chapterPath(url: String): String =
    url.substringBefore('#').substringBefore('?').substringAfter("://").substringAfter('/', "").trim('/').lowercase()

/** Rolou até o fim das páginas: perto do fim (o rodapé tem anúncio e reações) de um conteúdo longo, com [total] pixels, tela de [screen] e topo em [y]. */
internal fun reachedEnd(y: Int, screen: Int, total: Float): Boolean = total >= screen * 5f && y + screen >= total - screen * 1.5f

/**
 * O site acusou um bloqueador de anúncios. O app não bloqueia nada: a Cloudflare do site é que recusa o arquivo que ele
 * usa no teste, e isso volta sempre que a liberação dele vence (algumas horas).
 */
internal fun isBlockerNotice(pageText: String): Boolean = "bloqueador detectado" in pageText.lowercase()

/**
 * Lê o capítulo na página do próprio site, dentro do leitor, para as fontes que não entregam as páginas ao app.
 * O site aparece como é, com os anúncios e a verificação dele; do app são as barras, a troca de capítulo e o histórico.
 */
@Composable
fun SiteReader(check: SiteCheckException, onBack: () -> Unit, onReopen: (Long) -> Unit, openChapter: (Long) -> Unit, onChapterShown: (Long) -> Unit, onFalseBlocker: (() -> Unit)?) {
    val ctx = LocalContext.current
    val app = ctx.app
    val nav = LocalNav.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ReaderPrefs(ctx) }
    val source = remember { app.extensions.source(check.manga.source) as? HttpSource }

    var chapter by remember { mutableStateOf(check.chapter) }
    var read by remember { mutableStateOf(check.chapter.read) }
    var ordered by remember { mutableStateOf<List<Chapter>>(emptyList()) }
    var byPath by remember { mutableStateOf<Map<String, Chapter>>(emptyMap()) }
    LaunchedEffect(Unit) {
        ordered = readingOrder(app.db.chapters(check.manga.id))
        byPath = withContext(Dispatchers.Default) {
            ordered.mapNotNull { c -> runCatching { chapterPath(source!!.getChapterUrl(c.toSChapter())) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { it to c } }.toMap()
        }
    }
    val index = ordered.indexOfFirst { it.id == chapter.id }
    val prev = if (index > 0) ordered[index - 1] else null
    val next = if (index >= 0) ordered.getOrNull(index + 1) else null

    var web by remember { mutableStateOf<WebView?>(null) }
    var popup by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf<String?>(null) }
    var bars by remember { mutableStateOf(!prefs.hideControls) }
    var menu by remember { mutableStateOf(false) }
    var chapterList by remember { mutableStateOf(false) }

    fun showBars(show: Boolean) { bars = show; prefs.hideControls = !show }
    fun setRead(value: Boolean) {
        read = value
        val id = chapter.id
        app.scope.launch { app.db.markRead(listOf(id), value) }
    }
    fun closePopup() { popup?.let { p -> popup = null; (p.parent as? ViewGroup)?.removeView(p); p.destroy() } }

    /** O capítulo apareceu na tela: entra no histórico, sem mexer na página guardada por uma leitura no app. */
    fun shown(c: Chapter) {
        onChapterShown(c.id)
        app.scope.launch { app.db.saveProgress(c.id, c.lastPage, c.pageCount, false) }
    }

    /** O site trocou de capítulo pelos botões dele: título, anterior/próximo e histórico acompanham. */
    fun onUrl(url: String) {
        val c = byPath[chapterPath(url)] ?: return
        if (c.id == chapter.id) return
        chapter = c
        read = c.read
        // a lista é de quando a tela abriu: o capítulo pode ter sido lido de lá para cá
        scope.launch { app.db.getChapter(c.id)?.let { if (chapter.id == it.id) read = it.read } }
        shown(c)
    }
    val urlChanged by rememberUpdatedState(::onUrl)

    /** Chegou ao fim das páginas. A tela de espera ou anúncio é curta e fica de fora. */
    fun onScroll(w: WebView, y: Int) {
        @Suppress("DEPRECATION")
        val total = w.contentHeight * w.scale
        if (read || w.height == 0 || !reachedEnd(y, w.height, total)) return
        if (byPath[chapterPath(w.url.orEmpty())]?.id == chapter.id) setRead(true)
    }
    val scrolled by rememberUpdatedState(::onScroll)

    DisposableEffect(Unit) {
        view.keepScreenOn = prefs.keepOn
        onDispose { view.keepScreenOn = false; closePopup() }
    }
    LaunchedEffect(Unit) { shown(check.chapter) }

    // o aviso só aparece depois da verificação humana, que pode levar tempo: confere enquanto a página do capítulo está aberta
    val falseBlocker by rememberUpdatedState(onFalseBlocker)
    LaunchedEffect(web) {
        val w = web ?: return@LaunchedEffect
        while (falseBlocker != null) {
            delay(1500)
            // só no capítulo que a tela abriu: se a pessoa navegou no site, reabrir a tiraria de onde está
            if (popup != null || chapter.id != check.chapter.id || chapterPath(w.url.orEmpty()) != chapterPath(check.url)) continue
            if (isBlockerNotice(w.pageText())) {
                falseBlocker?.invoke()
                break
            }
        }
    }

    BackHandler(canGoBack) { web?.goBack() }
    BackHandler(popup != null) { popup?.let { if (it.canGoBack()) it.goBack() else closePopup() } }

    Box(Modifier.fillMaxSize().background(Canvas)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            if (bars) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(check.manga.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${chapter.name} · no site ${check.sourceName}", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ onReopen(chapter.id) }) { Icon(Icons.Default.Refresh, "Abrir de novo", tint = Color.White) }
                IconButton({ showBars(false) }) { Icon(Icons.Default.VisibilityOff, "Ler sem as opções", tint = Color.White) }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Mais opções", tint = Color.White) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Procurar outra fonte") }, { menu = false; nav.sourceHunt(check.manga.id) })
                        DropdownMenuItem({ Text("Recarregar só a página") }, { menu = false; failed = null; web?.reload() })
                    }
                }
            }
            if (progress in 1..99) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth(), color = AccentLight)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { c ->
                        siteWebView(c, app, source).apply {
                            webViewClient = object : SiteClient() {
                                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { failed = null }

                                // vale também para sites que trocam de capítulo sem recarregar a página
                                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                    canGoBack = view.canGoBack()
                                    urlChanged(url)
                                }

                                override fun onPageFinished(view: WebView, url: String) = CookieManager.getInstance().flush()

                                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                    if (request.isForMainFrame) failed = "Não foi possível abrir o site. Verifique a internet e tente de novo."
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }

                                // anúncio que abre outra janela: fica por cima, sem tomar o lugar do capítulo
                                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                                    if (!isUserGesture) return false
                                    closePopup()
                                    val p = siteWebView(view.context, app, source).apply {
                                        webViewClient = SiteClient()
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onCloseWindow(window: WebView) = closePopup()
                                        }
                                    }
                                    popup = p
                                    (resultMsg.obj as WebView.WebViewTransport).webView = p
                                    resultMsg.sendToTarget()
                                    return true
                                }
                            }
                            setOnScrollChangeListener { v, _, y, _, _ -> scrolled(v as WebView, y) }
                            val headers = source?.headers?.toMultimap()?.mapValues { it.value.firstOrNull().orEmpty() }?.filterKeys { !it.equals("User-Agent", true) }.orEmpty()
                            loadUrl(check.url, headers)
                            web = this
                        }
                    },
                    onRelease = { it.destroy() },
                    modifier = Modifier.fillMaxSize(),
                )
                failed?.let { msg -> Box(Modifier.fillMaxSize().background(Canvas)) { ErrorBox(msg) { failed = null; web?.reload() } } }
            }
            if (bars) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ prev?.let { openChapter(it.id) } }, enabled = prev != null) {
                    Icon(Icons.Default.SkipPrevious, "Capítulo anterior", tint = if (prev != null) Color.White else Color.Gray)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    TextButton({ setRead(!read) }) {
                        Icon(if (read) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null, tint = if (read) AccentLight else Color.White, modifier = Modifier.size(20.dp))
                        Text(if (read) "  Lido" else "  Marcar como lido", color = Color.White)
                    }
                }
                IconButton({ next?.let { openChapter(it.id) } }, enabled = next != null) {
                    Icon(Icons.Default.SkipNext, "Próximo capítulo", tint = if (next != null) Color.White else Color.Gray)
                }
                IconButton({ chapterList = true }) { Icon(Icons.AutoMirrored.Filled.List, "Todos os capítulos", tint = Color.White) }
            }
        }

        // mais alto que no leitor do app: embaixo ficam os botões do próprio site
        if (!bars) Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 12.dp, bottom = 140.dp).size(52.dp)
                .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .6f))
                .border(1.dp, Color.White.copy(alpha = .35f), RoundedCornerShape(50))
                .clickable(onClickLabel = "Mostrar as opções") { showBars(true) },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.Visibility, "Mostrar as opções", tint = Color.White) }

        popup?.let { p ->
            // pointerInput: os toques não passam para as barras que ficaram por baixo
            Column(Modifier.fillMaxSize().background(Canvas).pointerInput(Unit) {}.statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Janela aberta pelo site", color = Color.White, modifier = Modifier.weight(1f))
                    TextButton(::closePopup) {
                        Icon(Icons.Default.Close, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Text("  Voltar ao capítulo", color = Color.White)
                    }
                }
                AndroidView(
                    factory = { c -> FrameLayout(c) },
                    update = { box ->
                        if (p.parent !== box) {
                            (p.parent as? ViewGroup)?.removeView(p)
                            box.removeAllViews()
                            box.addView(p, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (chapterList) ChapterListSheet(check.manga, chapter.id, onClose = { chapterList = false }) { id -> chapterList = false; if (id != chapter.id) openChapter(id) }
}

/** Texto visível na página. */
private suspend fun WebView.pageText(): String = suspendCancellableCoroutine { c ->
    evaluateJavascript("document.body ? document.body.innerText.slice(0, 4000) : ''") { if (c.isActive) c.resume(it.orEmpty()) }
}

/** Só navega em páginas da web: links para abrir outros apps (loja, intent) são ignorados, para o anúncio não tirar a pessoa da leitura. */
private open class SiteClient : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !isWebUrl(request.url)
}

private fun isWebUrl(url: Uri) = url.scheme?.lowercase() in setOf("http", "https", "about", "data", "blob")

@SuppressLint("SetJavaScriptEnabled")
private fun siteWebView(ctx: android.content.Context, app: App, source: HttpSource?) = WebView(ctx).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = true
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    settings.setSupportMultipleWindows(true)
    // mesmo User-Agent da extensão, senão a verificação feita aqui não vale para ela
    settings.userAgentString = source?.headers?.get("User-Agent") ?: app.network.defaultUserAgentProvider()
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
}
