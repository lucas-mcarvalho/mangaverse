package com.mangaverse.mobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/** Animações que passam de uma tela para outra. Ficam por cima do `NavHost`, em [MotionHost]; as telas as pedem pela [Nav]. */

/** Capa que voa da grade até o cabeçalho da página do título. */
@Stable
class CoverFlight {
    class Trip(val sourceId: Long, val url: String, val from: Rect) {
        var to by mutableStateOf<Rect?>(null)
        /** Desistiu do voo (demorou, ou o destino não está na tela): a capa some onde está. */
        var lost by mutableStateOf(false)
    }

    var trip by mutableStateOf<Trip?>(null)
        internal set
    internal var attached = false

    /** A capa do cabeçalho não aparece enquanto a que voa não chega. */
    val hidesHeader: Boolean get() = trip?.lost == false

    fun depart(sourceId: Long, url: String?, from: LayoutCoordinates?) {
        if (!attached || Motion.reduced || url.isNullOrBlank() || from?.isAttached != true) return
        trip = Trip(sourceId, url, from.rectInRoot())
    }

    /** Onde o cabeçalho está agora. Ele pode andar durante o voo, com a transição da tela. */
    fun land(header: LayoutCoordinates) {
        val trip = trip ?: return
        val rect = header.rectInRoot()
        val screen = header.findRootCoordinates().size
        val seen = minOf(rect.bottom, screen.height.toFloat()) - maxOf(rect.top, 0f)
        if (seen >= rect.height * .6f) trip.to = rect else if (trip.to == null) trip.lost = true
    }

    /** A página abriu já rolada: não há cabeçalho para onde voar. */
    fun abandon() { trip?.lost = true }
    fun cancel() { trip = null }
}

fun LayoutCoordinates.rectInRoot() = Rect(positionInRoot(), size.toSize())

/** Cortina diagonal com o número do próximo capítulo. Fecha, troca de capítulo e abre quando ele está pronto. */
@Stable
class ChapterCurtain {
    internal class Request(val label: String, val open: () -> Unit) { val ready = CompletableDeferred<Unit>() }

    internal var request by mutableStateOf<Request?>(null)
    internal var attached = false

    fun close(label: String, open: () -> Unit) {
        if (!attached || Motion.reduced) open() else if (request == null) request = Request(label, open)
    }

    /** O capítulo novo já tem o que mostrar. */
    fun ready() { request?.ready?.complete(Unit) }
}

/** Troca de tema que se espalha num círculo a partir do ponto tocado. */
@Stable
class ThemeSpread {
    internal class Request(val center: Offset, private var change: (() -> Unit)?) {
        fun apply() { change?.also { change = null }?.invoke() }
    }

    internal var request by mutableStateOf<Request?>(null)
    internal var attached = false

    fun from(center: Offset, change: () -> Unit) {
        if (!attached || Motion.reduced) return change()
        request?.apply()
        request = Request(center, change)
    }
}

@Composable
fun MotionHost(nav: Nav, content: @Composable () -> Unit) {
    DisposableEffect(nav) {
        nav.flight.attached = true
        nav.curtain.attached = true
        nav.theme.attached = true
        onDispose {
            nav.flight.attached = false
            nav.curtain.attached = false
            nav.theme.attached = false
        }
    }
    Box(Modifier.fillMaxSize().themeSpread(nav.theme)) {
        content()
        nav.flight.trip?.let { key(it) { FlyingCover(nav.flight, it) } }
        nav.curtain.request?.let { key(it) { CurtainPanel(nav.curtain, it) } }
    }
}

@Composable
private fun FlyingCover(flight: CoverFlight, trip: CoverFlight.Trip) {
    val progress = remember { Animatable(0f) }
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        try {
            withTimeoutOrNull(Motion.COVER_WAIT.toLong()) { snapshotFlow { trip.to != null || trip.lost }.first { it } }
            if (trip.to != null && !trip.lost) progress.animateTo(1f, Motion.ease(Motion.COVER))
            else {
                trip.lost = true
                alpha.animateTo(0f, Motion.fade(Motion.EXIT))
            }
        } finally {
            if (flight.trip === trip) flight.trip = null
        }
    }
    val size = with(LocalDensity.current) { trip.from.size.toDpSize() }
    Box(
        Modifier.size(size).clearAndSetSemantics { }.graphicsLayer {
            val t = progress.value
            val from = trip.from
            val to = trip.to ?: from
            val way = to.center - from.center
            val distance = hypot(way.x, way.y)
            // arco: sai um pouco da reta, sempre por cima
            val lift = sin(PI.toFloat() * t) * minOf(distance * .16f, 56.dp.toPx())
            val normal = if (distance < 1f) Offset.Zero else Offset(way.y, -way.x) / distance * (if (way.x < 0) -1f else 1f)
            val center = from.center + way * t + normal * lift
            val scale = 1f + (to.width / from.width - 1f) * t
            transformOrigin = TransformOrigin.Center
            translationX = center.x - this.size.width / 2
            translationY = center.y - this.size.height / 2
            scaleX = scale
            scaleY = scale
            rotationZ = sin(PI.toFloat() * t) * (if (way.x < 0) -5f else 5f)
            this.alpha = alpha.value
        },
    ) { Cover(trip.sourceId, trip.url, Modifier.fillMaxSize()) }
}

@Composable
private fun CurtainPanel(curtain: ChapterCurtain, request: ChapterCurtain.Request) {
    // 0 a 1 fecha; 1 a 2 abre
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        try {
            sweep.animateTo(1f, Motion.ease(Motion.CURTAIN))
            request.open()
            withTimeoutOrNull(1500) { request.ready.await() }
            sweep.animateTo(2f, Motion.ease(Motion.CURTAIN))
        } finally {
            if (curtain.request === request) curtain.request = null
        }
    }
    Box(
        Modifier.fillMaxSize().clearAndSetSemantics { }
            // nada recebe toque enquanto a cortina passa
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
            .drawWithContent { clipPath(diagonal(size, sweep.value)) { this@drawWithContent.drawContent() } }
            .background(AccentLight).halftone(Canvas.copy(alpha = .3f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(request.label, color = Canvas, fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 128.sp, maxLines = 1)
    }
}

/** Faixa diagonal que entra pela direita ([sweep] de 0 a 1) e sai pela esquerda (de 1 a 2). */
internal fun diagonal(size: Size, sweep: Float): Path {
    val slant = size.width * .3f
    fun edge(t: Float) = size.width - (size.width + slant) * t
    val left = edge(sweep.coerceAtMost(1f))
    val right = edge((sweep - 1f).coerceAtLeast(0f))
    return Path().apply {
        moveTo(left + slant, 0f)
        lineTo(right + slant, 0f)
        lineTo(right, size.height)
        lineTo(left, size.height)
        close()
    }
}

@Composable
private fun Modifier.themeSpread(spread: ThemeSpread): Modifier {
    val layer = rememberGraphicsLayer()
    var capturing by remember { mutableStateOf(false) }
    // a tela como era antes da troca; o círculo abre um buraco nela
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    val radius = remember { Animatable(0f) }
    val request = spread.request
    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        try {
            radius.snapTo(0f)
            capturing = true
            withFrameNanos { }
            withFrameNanos { }
            // sem a foto da tela antiga, a cor só troca na hora
            before = try { layer.toImageBitmap() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            capturing = false
            request.apply()
            if (before != null) radius.animateTo(1f, Motion.ease(Motion.THEME))
        } finally {
            request.apply()
            capturing = false
            before = null
            if (spread.request === request) spread.request = null
        }
    }
    return drawWithContent {
        if (capturing) {
            layer.record {
                drawRect(Canvas)
                this@drawWithContent.drawContent()
            }
            drawLayer(layer)
        } else drawContent()
        val old = before
        val center = request?.center
        if (old != null && center != null) {
            val far = hypot(maxOf(center.x, size.width - center.x), maxOf(center.y, size.height - center.y))
            val hole = Path().apply { addOval(Rect(center, far * radius.value)) }
            clipPath(hole, ClipOp.Difference) { drawImage(old) }
        }
    }
}
