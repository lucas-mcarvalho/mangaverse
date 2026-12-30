package com.mangaverse.mobile.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas as Drawing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.mobile.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.hypot

// ---------------------------------------------------------------------------------------------------------------
// As regras, sem tela: quando mostrar, quando pular, quando esperar

/** [BOOK]: a abertura inteira. [FADE]: só a logo e um fade (aberto por uma notificação). [NONE]: direto para o app. */
enum class OpeningKind { NONE, FADE, BOOK }

/** App que ainda estava na memória, ou tela restaurada pelo Android: ninguém está esperando nada carregar. */
fun openingKind(inMemory: Boolean, restored: Boolean, fromNotification: Boolean): OpeningKind = when {
    inMemory || restored -> OpeningKind.NONE
    fromNotification -> OpeningKind.FADE
    else -> OpeningKind.BOOK
}

/** [SHOW]: o livro. [WAIT]: passou do normal, o Nori conta o que falta. [REVEAL]: o app aparece. */
enum class OpeningStep { SHOW, WAIT, REVEAL }

/** O que mostrar [elapsed] ms depois do primeiro quadro. [intro]: o mínimo para o livro ser visto; [limit]: entra mesmo sem estar pronto. */
fun openingStep(elapsed: Long, ready: Boolean, intro: Int, limit: Int?): OpeningStep = when {
    ready && elapsed >= intro -> OpeningStep.REVEAL
    limit != null && elapsed >= limit -> OpeningStep.REVEAL
    elapsed >= Motion.OPENING_WAIT -> OpeningStep.WAIT
    else -> OpeningStep.SHOW
}

/** Janelas que o app abre sozinho, uma de cada vez e nesta ordem. */
enum class Notice { NONE, WELCOME, NEWS, PERMISSION, UPDATE }

fun nextNotice(opened: Boolean, welcome: Boolean, inGuide: Boolean, news: Boolean, askPermission: Boolean = false): Notice = when {
    !opened -> Notice.NONE
    welcome -> Notice.WELCOME
    inGuide -> Notice.NONE
    news -> Notice.NEWS
    askPermission -> Notice.PERMISSION
    else -> Notice.UPDATE
}

/** Como os blocos do Início entram: subindo (celular) ou de vários lados, como quadros de mangá (Windows). */
enum class Entrance { RISE, PANELS }

// ---------------------------------------------------------------------------------------------------------------

/** A abertura em andamento. Quem carrega avisa por [library] e [sources]; as telas só leem. */
@Stable
class Opening(val kind: OpeningKind, private val intro: Int = 0, private val limit: Int? = null, val entrance: Entrance = Entrance.RISE) {
    /** Histórico e biblioteca lidos do banco. */
    var library by mutableStateOf(false)
    /** Extensões instaladas carregadas. */
    var sources by mutableStateOf(false)
    /** O Início foi desenhado com o que está salvo. */
    var ready by mutableStateOf(false)

    var step by mutableStateOf(if (kind == OpeningKind.NONE) OpeningStep.REVEAL else OpeningStep.SHOW)
        private set
    /** Nada mais da abertura na tela. */
    var done by mutableStateOf(kind == OpeningKind.NONE)
        private set
    /** Os blocos já podem entrar. */
    var entering by mutableStateOf(kind == OpeningKind.NONE)
        private set
    /** Nada mais cobre o app (os últimos blocos ainda podem estar entrando). */
    val uncovered by derivedStateOf { done || clock.value >= Motion.DOORS }
    /** Relógio dos blocos, em ms. */
    internal val clock = Animatable(if (kind == OpeningKind.NONE) END else 0f)

    /** O que falta de verdade. */
    val loading: String get() = if (!library) "Abrindo sua biblioteca" else "Preparando as fontes"

    /** Parada: só a logo e um fade. */
    val still: Boolean get() = kind == OpeningKind.FADE || Motion.reduced

    /** Espera a hora de revelar, contando a partir do próximo quadro. */
    suspend fun awaitReveal() {
        val start = withFrameMillis { it }
        while (step != OpeningStep.REVEAL) withFrameMillis { step = openingStep(it - start, ready, if (still) 0 else intro, limit) }
    }

    /** Começa a entrada dos blocos e volta quando ela termina. */
    suspend fun enter() {
        entering = true
        if (still) clock.snapTo(END) else clock.animateTo(END, tween(END.toInt(), easing = LinearEasing))
    }

    fun finish() { step = OpeningStep.REVEAL; entering = true; done = true }

    companion object {
        /** Blocos além deste entram junto com ele. */
        private const val BLOCKS = 9
        internal const val END = (BLOCKS * Motion.PANEL_STAGGER + Motion.SCREEN).toFloat()
        val none = Opening(OpeningKind.NONE)

        internal fun progress(clock: Float, index: Int, stagger: Int): Float =
            Motion.Curve.transform(((clock - index.coerceAtMost(BLOCKS) * stagger) / Motion.SCREEN).coerceIn(0f, 1f))
    }
}

val LocalOpening = staticCompositionLocalOf { Opening.none }

/** Entrada de um elemento, o [index]-ésimo da fila, vindo de ([dx], [dy]). Sem abertura não custa nada. */
fun Modifier.enters(opening: Opening, index: Int, stagger: Int, dx: Dp = 0.dp, dy: Dp = 0.dp): Modifier = if (opening.done) this else graphicsLayer {
    val t = Opening.progress(opening.clock.value, index, stagger)
    alpha = t
    translationX = dx.toPx() * (1f - t)
    translationY = dy.toPx() * (1f - t)
}

/** Bloco do Início. No Windows o primeiro vem da esquerda e os outros, da direita e de baixo, como quadros se encaixando. */
fun Modifier.homeBlock(opening: Opening, index: Int): Modifier = when {
    opening.entrance == Entrance.RISE -> enters(opening, index, Motion.BLOCK_STAGGER, dy = 24.dp)
    index == 0 -> enters(opening, 0, Motion.PANEL_STAGGER, dx = (-96).dp)
    index % 2 == 1 -> enters(opening, index, Motion.PANEL_STAGGER, dx = 96.dp)
    else -> enters(opening, index, Motion.PANEL_STAGGER, dy = 72.dp)
}

/** O Início cresce de 90% a 100% enquanto as portas abrem. */
fun Modifier.behindDoors(opening: Opening): Modifier = if (opening.done || opening.still) this else graphicsLayer {
    val t = Motion.Curve.transform((opening.clock.value / Motion.DOORS).coerceIn(0f, 1f))
    scaleX = .9f + .1f * t
    scaleY = scaleX
}

// ---------------------------------------------------------------------------------------------------------------
// Celular: do ícone às portas

/**
 * Cobre o app enquanto ele carrega. [icon]: onde o ícone da tela do sistema está (os 108 × 108 da logo), `null` enquanto ela não
 * sai da frente; a animação só começa aí. [mask]: o formato do fundo do ícone neste aparelho, em 100 × 100 (`null` = círculo).
 */
@Composable
fun DoorsOpening(opening: Opening, icon: Rect?, mask: Path? = null) {
    if (opening.done) return
    val ground = remember { Animatable(0f) }
    val open = remember { Animatable(1f) }
    val panels = remember { listOf(Animatable(1f), Animatable(1f)) }
    val grow = remember { Animatable(0f) }
    val alpha = remember { Animatable(1f) }

    LaunchedEffect(icon != null) {
        if (icon == null) return@LaunchedEffect
        try {
            coroutineScope {
                if (!opening.still) {
                    launch { ground.animateTo(1f, Motion.ease(Motion.OPENING_GROW)) }
                    launch {
                        open.animateTo(0f, Motion.ease(Motion.BOOK_CLOSE))
                        panels.forEachIndexed { i, p -> p.snapTo(0f); launch { delay(i * Motion.TAP.toLong()); p.animateTo(1f, Motion.ease(Motion.EXIT)) } }
                        open.animateTo(1f, Motion.Book())
                    }
                }
                opening.awaitReveal()
                if (opening.still) {
                    launch { opening.enter() }
                    alpha.animateTo(0f, tween(Motion.FADE, easing = LinearEasing))
                } else {
                    grow.animateTo(1f, Motion.ease(Motion.PAGES))
                    // a última parte: as portas abrem no mesmo relógio em que o Início sobe
                    opening.enter()
                }
            }
        } finally {
            // interrompida ou não, a abertura nunca fica na frente do app
            opening.finish()
        }
    }

    OpeningCover(opening, Modifier.graphicsLayer { this.alpha = alpha.value }) {
        Drawing(Modifier.fillMaxSize()) {
            if (grow.value >= 1f) return@Drawing // as páginas já cobrem tudo
            drawRect(OpeningGround)
            // o fundo do ícone cresce até virar a tela
            val at = icon ?: defaultIcon(size, ICON.toPx())
            val radius = at.width * (72f / 108f) / 2
            val cover = hypot(size.width, size.height) / 2 + (at.center - size.centerOffset()).getDistance()
            val now = radius + (cover - radius) * ground.value
            if (mask == null) drawCircle(BookGround, now, at.center)
            // os cantos de alguns formatos ficam para dentro do círculo: cresce um pouco mais
            else withTransform({
                translate(at.center.x, at.center.y)
                (now * (1f + .25f * ground.value) / 50f).let { scale(it, it, Offset.Zero) }
                translate(-50f, -50f)
            }) { drawPath(mask, BookGround) }
        }
        OpeningNote(opening, below = 48.dp)
        Drawing(Modifier.fillMaxSize()) {
            val doors = if (grow.value < 1f) 0f else Motion.Curve.transform((opening.clock.value / Motion.DOORS).coerceIn(0f, 1f))
            if (doors < 1f) drawBook(icon ?: defaultIcon(size, ICON.toPx()), open.value, { panels[it].value }, grow.value, doors)
        }
    }
}

private val ICON = 240.dp
private fun Size.centerOffset() = Offset(width / 2, height / 2)
private fun defaultIcon(screen: Size, side: Float) = Rect(screen.centerOffset() - Offset(side / 2, side / 2), Size(side, side))

/** Por cima do app. Até a revelação segura os toques; depois eles já valem para a tela de baixo. */
@Composable
fun OpeningCover(opening: Opening, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val hold = if (opening.step == OpeningStep.REVEAL) Modifier
    else Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
    Box(modifier.fillMaxSize().then(hold), content = content)
}

/** [below]: metade da altura do livro, que fica no centro. Demorou: o Nori aparece e diz o que está carregando. A barra não tem porcentagem porque não há uma verdadeira. */
@Composable
fun OpeningNote(opening: Opening, below: Dp) = BoxWithConstraints(Modifier.fillMaxSize()) {
    // celular deitado, janela baixa: o Nori diminui para não encostar no livro
    val low = maxHeight / 2 - below < 176.dp
    AnimatedVisibility(
        opening.step == OpeningStep.WAIT, Modifier.align(Alignment.TopCenter).padding(top = maxHeight / 2 + below + if (low) 8.dp else 28.dp),
        enter = fadeIn(Motion.fade(Motion.SCREEN)), exit = fadeOut(Motion.fade()),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (low) 6.dp else 12.dp)) {
            SwayingNori(Pose.READ, Modifier.size(if (low) 52.dp else 84.dp))
            Text(
                opening.loading, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (!Motion.reduced) LinearProgressIndicator(Modifier.width(168.dp), color = BookCoral, trackColor = Color.White.copy(alpha = .14f))
        }
    }
}

/** Sem internet ao abrir, com algo baixado para ler: avisa uma vez, some sozinho. [quiet]: há outra janela na frente. */
@Composable
fun BoxScope.OfflineNotice(opening: Opening, quiet: Boolean) {
    if (opening.kind != OpeningKind.BOOK) return
    val app = LocalContext.current.app
    var pending by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(opening.done) {
        if (!opening.done || !withContext(Dispatchers.IO) { isOffline(app) }) return@LaunchedEffect
        // a lista de baixados é lida do disco logo ao abrir
        pending = withTimeoutOrNull(3_000) { app.downloads.downloaded.first { it.isNotEmpty() } } != null
    }
    LaunchedEffect(pending, quiet) {
        if (!pending || quiet) return@LaunchedEffect
        shown = true
        pending = false
    }
    LaunchedEffect(shown) { if (shown) { delay(Motion.NOTICE.toLong()); shown = false } }
    AnimatedVisibility(
        shown, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 88.dp).widthIn(max = 480.dp),
        enter = fadeIn(Motion.fade(Motion.SCREEN)) + slideInVertically(Motion.ease(Motion.SCREEN)) { it },
        exit = fadeOut(Motion.fade()) + slideOutVertically(Motion.ease(Motion.SCREEN)) { it },
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(Surface2).padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Nori(Pose.READ, Modifier.size(52.dp))
            Text(
                "Sem internet. Os capítulos baixados estão prontos para ler.", fontSize = 14.sp,
                modifier = Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
