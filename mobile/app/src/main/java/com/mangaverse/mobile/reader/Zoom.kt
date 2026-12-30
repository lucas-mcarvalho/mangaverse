package com.mangaverse.mobile.reader

import kotlinx.coroutines.Job
import com.mangaverse.mobile.ui.Motion
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max

const val MAX_ZOOM = 4f
const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * Zoom e deslocamento de uma área (uma página ou a coluna inteira do modo vertical). Com zoom 1 os gestos de um dedo
 * passam para quem está embaixo (paginador ou lista); com zoom, um dedo arrasta a imagem.
 */
@Stable
class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var size = IntSize.Zero
    /** Só desloca na horizontal (modo vertical: o eixo Y é a rolagem da lista). */
    var horizontalOnly = false

    val zoomed get() = scale > 1.01f

    private fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1) / 2f
        val maxY = if (horizontalOnly) 0f else size.height * (s - 1) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    /** Quadro em destaque na leitura quadro a quadro, em pixels da área; o resto escurece ([dim]). */
    var frame by mutableStateOf<Rect?>(null)
        private set
    var dim by mutableFloatStateOf(0f)
        private set
    private var job: Job? = null

    private fun stop() {
        job?.cancel()
        frame = null
        dim = 0f
    }

    /** Aplica pinça em torno de `centroid` (coordenadas da área) e arrasto. Devolve o deslocamento vertical não usado. */
    fun transform(zoom: Float, pan: Offset, centroid: Offset): Float {
        stop()
        val newScale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
        val center = Offset(size.width / 2f, size.height / 2f)
        // mantém o ponto sob os dedos no lugar ao mudar o zoom
        val k = newScale / scale
        var o = (centroid - center) * (1 - k) + offset * k + pan
        if (horizontalOnly) o = Offset(o.x, 0f)
        val clamped = clamp(o, newScale)
        scale = newScale
        offset = clamped
        return if (horizontalOnly) pan.y else 0f
    }

    private fun move(scope: CoroutineScope, toScale: Float, toOffset: Offset, toFrame: Rect?, spec: FiniteAnimationSpec<Float>) {
        job?.cancel()
        val fromScale = scale
        val fromOffset = offset
        val fromFrame = frame ?: toFrame
        val fromDim = dim
        val toDim = if (toFrame != null) FRAME_DIM else 0f
        frame = fromFrame
        job = scope.launch {
            animate(0f, 1f, animationSpec = spec) { t, _ ->
                scale = (fromScale + (toScale - fromScale) * t).coerceAtLeast(1f)
                offset = fromOffset + (toOffset - fromOffset) * t
                if (fromFrame != null) frame = lerp(fromFrame, toFrame ?: fromFrame, t)
                dim = (fromDim + (toDim - fromDim) * t).coerceIn(0f, 1f)
            }
            frame = toFrame
        }
    }

    private fun scaleFor(r: Rect) = (minOf(size.width / r.width.coerceAtLeast(1f), size.height / r.height.coerceAtLeast(1f)) * .94f).coerceIn(1f, MAX_ZOOM)
    private fun centerOn(r: Rect, s: Float) = (Offset(size.width / 2f, size.height / 2f) - r.center) * s

    /** Duplo toque: aproxima o quadro tocado ([panel]) ou, sem ele, o ponto; com zoom, volta ao tamanho normal. */
    fun toggle(scope: CoroutineScope, at: Offset, panel: Rect? = null) {
        if (zoomed) return move(scope, 1f, Offset.Zero, null, Motion.Zoom())
        val s = panel?.let(::scaleFor)?.takeIf { it > 1.15f }
        if (panel != null && s != null) return move(scope, s, clamp(centerOn(panel, s), s), null, Motion.Zoom())
        val center = Offset(size.width / 2f, size.height / 2f)
        move(scope, DOUBLE_TAP_ZOOM, clamp((center - at) * (DOUBLE_TAP_ZOOM - 1), DOUBLE_TAP_ZOOM), null, Motion.Zoom())
    }

    /** Câmera da leitura quadro a quadro: enquadra [panel] e escurece o resto. */
    fun focus(scope: CoroutineScope, panel: Rect) {
        val s = scaleFor(panel)
        move(scope, s, centerOn(panel, s), panel, Motion.ease(Motion.PANEL))
    }

    fun reset() {
        stop()
        scale = 1f
        offset = Offset.Zero
    }
}

private const val FRAME_DIM = .75f

fun Modifier.zoomLayer(state: ZoomState) = graphicsLayer {
    scaleX = state.scale
    scaleY = state.scale
    translationX = state.offset.x
    translationY = state.offset.y
}.drawWithContent {
    drawContent()
    val f = state.frame
    if (f != null && state.dim > 0f) {
        val rest = Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addRect(f) }
        drawPath(rest, Color.Black.copy(alpha = state.dim))
    }
}

/**
 * Gestos de zoom. Roda no passe inicial para "pegar" a pinça antes do paginador/lista. `onVerticalPan` recebe o
 * arrasto vertical quando o zoom só desloca na horizontal (a lista rola por ele).
 */
fun Modifier.zoomGestures(state: ZoomState, onVerticalPan: ((Float) -> Unit)? = null) = pointerInput(state) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val fingers = event.changes.count { it.pressed }
            if (fingers >= 2 || (state.zoomed && state.frame == null && fingers == 1)) {
                val zoom = if (fingers >= 2) event.calculateZoom() else 1f
                val pan = event.calculatePan()
                val centroid = event.calculateCentroid(useCurrent = true)
                if (zoom != 1f || pan != Offset.Zero) {
                    val rest = state.transform(zoom, pan, if (centroid == Offset.Unspecified) Offset(size.width / 2f, size.height / 2f) else centroid)
                    if (rest != 0f) onVerticalPan?.invoke(rest / max(1f, state.scale))
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** Toques: simples (zonas de navegação/menu) e duplo (zoom). */
@Composable
fun Modifier.readerTaps(onTap: (Offset, IntSize) -> Unit, onDoubleTap: (Offset) -> Unit): Modifier {
    val tap by rememberUpdatedState(onTap)
    val double by rememberUpdatedState(onDoubleTap)
    return pointerInput(Unit) { detectTapGestures(onDoubleTap = { double(it) }, onTap = { tap(it, size) }) }
}
