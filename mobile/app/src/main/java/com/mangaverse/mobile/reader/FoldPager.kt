package com.mangaverse.mobile.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.mangaverse.mobile.ui.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Posição do leitor com a página que dobra. [current] já é o destino quando a virada começa: virar rápido em sequência conclui
 * a folha anterior na hora e começa a seguinte. Só a folha [Turn.lo] se move; ir para trás é a mesma dobra, ao contrário.
 */
@Stable
class FoldState(val count: Int, start: Int) {
    class Turn(val lo: Int, t: Float) {
        var t by mutableFloatStateOf(t)
    }

    var current by mutableIntStateOf(start)
        private set
    var turn by mutableStateOf<Turn?>(null)
        private set
    var tilt by mutableFloatStateOf(DEFAULT_TILT)
    /** Sem efeito: a página troca na hora e não segue o dedo. */
    var plain by mutableStateOf(false)
    internal val still get() = plain || Motion.reduced
    private var job: Job? = null

    fun snapTo(page: Int) {
        job?.cancel()
        turn = null
        current = page.coerceIn(0, count - 1)
    }

    fun turnTo(page: Int, scope: CoroutineScope) {
        val from = current
        if (page == from || page !in 0 until count) return
        if (still || abs(page - from) != 1) return snapTo(page)
        val lo = minOf(page, from)
        val end = if (page > from) 1f else 0f
        val active = turn?.takeIf { it.lo == lo }
        job?.cancel()
        current = page
        if (active == null) tilt = DEFAULT_TILT
        // mudou de ideia no meio: volta de onde a folha está
        val sheet = active ?: Turn(lo, 1f - end)
        run(sheet, end, (Motion.TURN * abs(end - sheet.t).coerceAtLeast(.4f)).toInt(), scope)
    }

    private fun run(sheet: Turn, end: Float, ms: Int, scope: CoroutineScope) {
        turn = sheet
        job = scope.launch {
            animate(sheet.t, end, animationSpec = Motion.ease(ms)) { v, _ -> sheet.t = v }
            if (turn === sheet) turn = null
        }
    }

    /** O dedo pegou a página: uma virada em andamento se completa. */
    fun grab() { job?.cancel(); turn = null }

    /** [part]: quanto da folha o dedo já levantou, no sentido de [forward]. Devolve `false` se não há página para esse lado. */
    fun lift(forward: Boolean, part: Float): Boolean {
        val other = current + if (forward) 1 else -1
        if (other !in 0 until count) { turn = null; return false }
        val lo = minOf(current, other)
        val t = if (forward) part else 1f - part
        turn?.takeIf { it.lo == lo }?.let { it.t = t } ?: run { turn = Turn(lo, t) }
        return true
    }

    /** Soltou: termina a virada ([commit]) ou devolve a folha. */
    fun release(commit: Boolean, scope: CoroutineScope) {
        val sheet = turn ?: return
        val ahead = sheet.lo == current
        if (commit) current = if (ahead) current + 1 else current - 1
        run(sheet, if (sheet.lo == current) 0f else 1f, Motion.TURN_RELEASE, scope)
    }

    private companion object { const val DEFAULT_TILT = .55f }
}

/** Contorno de uma página de proporção [ratio] (altura ÷ largura) encaixada na área; `null` = ainda sem imagem, vale a área toda. */
fun fitted(ratio: Float?, area: Size): Rect {
    if (ratio == null || ratio <= 0f || area.width <= 0f) return Rect(Offset.Zero, area)
    val w = minOf(area.width, area.height / ratio)
    return Rect(Offset((area.width - w) / 2, (area.height - w * ratio) / 2), Size(w, w * ratio))
}

/**
 * Páginas para os lados com dobra de papel. A atual e as vizinhas ficam montadas (já carregando); a folha que vira é gravada
 * uma vez por quadro e desenhada duas: a parte plana e, refletida, o verso. Arrastar não refaz nenhuma tela.
 */
@Composable
fun FoldPager(state: FoldState, rtl: Boolean, bg: Color, enabled: Boolean, ratio: (Int) -> Float?, pull: NextPull, page: @Composable (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val nudge = remember { Animatable(0f) }
    val appear = remember { Animatable(1f) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val fast = with(LocalDensity.current) { 420.dp.toPx() }
    val finger = remember { FloatArray(2) } // altura do dedo e deslocamento no sentido da leitura
    fun paper(lo: Int): Rect {
        val size = Size(area.width.toFloat(), area.height.toFloat())
        val a = fitted(ratio(lo), size)
        if (lo + 1 >= state.count - 1) return a
        val b = fitted(ratio(lo + 1), size)
        return Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }
    fun drag(total: Float) {
        if (area.width == 0) return
        val forward = total > 0
        val last = state.current == state.count - 1
        pull.set(if (forward && last) total else 0f)
        if (state.still) return
        val span = foldSpan(area.width.toFloat(), paper(minOf(state.current, state.current + if (forward) 1 else -1).coerceAtLeast(0)), rtl)
        state.tilt = ((finger[0] / area.height - .42f) * 2.4f).coerceIn(-1f, 1f)
        val lifted = total != 0f && state.lift(forward, (abs(total) / (span.endInclusive - span.start)).coerceIn(0f, 1f))
        // sem página para esse lado, ela resiste
        scope.launch { nudge.snapTo(if (lifted) 0f else total * .18f * (if (rtl) 1f else -1f)) }
    }
    fun release(velocity: Float) {
        scope.launch { nudge.animateTo(0f, Motion.ease(Motion.SCREEN)) }
        val total = finger[1]
        val flick = abs(velocity) > fast && velocity > 0 == total > 0
        val part = state.turn?.let { if (it.lo == state.current) it.t else 1f - it.t } ?: 0f
        val commit = part > .2f || abs(total) > area.width * .2f || flick
        // a página não seguiu o dedo, só troca
        if (state.still) { if (commit) state.snapTo(state.current + if (total > 0) 1 else -1) } else state.release(commit, scope)
    }
    LaunchedEffect(state.current) { if (Motion.reduced && !state.plain) { appear.snapTo(0f); appear.animateTo(1f, Motion.fade()) } }

    val dragging = rememberDraggableState { d -> finger[1] += if (rtl) d else -d; drag(finger[1]) }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { area = it }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()?.let { finger[0] = it.position.y } } }
            .draggable(
                dragging, Orientation.Horizontal, enabled,
                onDragStarted = { state.grab(); finger[1] = 0f }, onDragStopped = { v -> release(if (rtl) v else -v) },
            )
            .graphicsLayer { translationX = nudge.value },
    ) {
        val turn = state.turn
        val shown = setOfNotNull(state.current - 1, state.current, state.current + 1, turn?.lo, turn?.lo?.plus(1)).filter { it in 0 until state.count }.sorted()
        shown.forEach { p ->
            key(p) {
                val top = turn?.lo == p
                val visible = if (turn != null) top || p == turn.lo + 1 else p == state.current
                Box(
                    Modifier.fillMaxSize().zIndex(if (top) 1f else 0f)
                        // fora da vista e do toque, mas já carregando
                        .offset { if (visible) IntOffset.Zero else IntOffset(area.width * 2, 0) }
                        .then(if (p == state.current) Modifier else Modifier.clearAndSetSemantics { })
                        .drawWithContent {
                            if (top && turn != null) drawFold(layer, foldAt(turn.t, size.width, size.height, paper(p), rtl, state.tilt), bg)
                            else drawContent()
                        }
                        .graphicsLayer { alpha = if (p == state.current) appear.value else 1f },
                ) { page(p) }
            }
        }
    }
}

private val Paper = Color(0xFFF6F0E4)

private fun List<Offset>.toPath() = Path().apply {
    if (size < 3) return@apply
    moveTo(first().x, first().y)
    for (i in 1 until size) lineTo(this@toPath[i].x, this@toPath[i].y)
    close()
}

/** Faixa ao longo da dobra, de [from] a [to] pixels dela (na horizontal, antes de inclinar). */
private fun DrawScope.strip(at: Offset, degrees: Float, from: Float, to: Float, brush: Brush, alpha: Float = 1f) = withTransform({
    translate(at.x, at.y)
    rotate(degrees, Offset.Zero)
}) { drawRect(brush, Offset(minOf(from, to), -size.height * 2), Size(abs(to - from), size.height * 4), alpha.coerceIn(0f, 1f)) }

private fun ContentDrawScope.drawFold(layer: GraphicsLayer, f: FoldShape, bg: Color) {
    layer.record {
        drawRect(bg)
        this@drawFold.drawContent()
    }
    // para que lado fica a página de baixo, vista da dobra
    val s = if (f.edge.x <= f.crease.x) 1f else -1f
    val cast = 72.dp.toPx() * s
    strip(f.crease, f.degrees, 0f, cast, Brush.horizontalGradient(listOf(Color.Black.copy(.62f), Color.Transparent), 0f, cast), f.strength)
    clipPath(f.front.toPath()) {
        drawLayer(layer)
        val edge = -56.dp.toPx() * s
        strip(f.edge, f.degrees * 2, 0f, edge, Brush.horizontalGradient(listOf(Color.Black.copy(.45f), Color.Transparent), 0f, edge), f.strength)
    }
    withTransform({ transform(f.reflect) }) {
        clipPath(f.lifted.toPath()) {
            drawLayer(layer)
            // o verso: papel, com a página do outro lado aparecendo de leve
            drawRect(Paper.copy(alpha = .84f))
        }
    }
    // volume: sombra na dobra, um brilho logo depois e o resto do papel caindo na sombra
    clipPath(f.flap.toPath()) {
        val curve = -(size.width * .4f).coerceAtMost(f.width).coerceAtLeast(1f) * s
        strip(
            // além da borda: a ponta inclinada passa da largura do papel
            f.crease, f.degrees, 0f, -(f.width + size.width) * s,
            Brush.horizontalGradient(
                0f to Color.Black.copy(.6f), .09f to Color.Black.copy(.13f), .19f to Color.White.copy(.35f), .38f to Color.Transparent,
                .7f to Color.Transparent, 1f to Color.Black.copy(.18f), startX = 0f, endX = curve,
            ),
        )
    }
}
