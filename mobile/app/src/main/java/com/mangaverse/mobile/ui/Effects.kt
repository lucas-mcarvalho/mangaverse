package com.mangaverse.mobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas as Drawing
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.absoluteValue
import kotlin.math.cos
import kotlin.math.sin

/** Retícula de pontos, a textura do app. */
fun Modifier.halftone(color: Color): Modifier = drawWithCache {
    val step = 8.dp.toPx()
    val dots = Path().apply {
        for (y in 0..(size.height / step).toInt()) for (x in 0..(size.width / step).toInt()) {
            addOval(androidx.compose.ui.geometry.Rect(Offset((x + .5f * (y % 2)) * step, y * step), step * .15f))
        }
    }
    onDrawBehind { drawPath(dots, color) }
}

// ---------------------------------------------------------------------------------------------------------------
// Capas

/** Entrada em cascata de uma fileira, uma vez por abertura do app: não volta ao rolar nem quando os dados recarregam. */
@Stable
class Cascade internal constructor(played: Boolean) {
    internal val clock = Animatable(if (played) END else 0f)

    internal companion object {
        const val STEPS = 12
        const val END = (STEPS * Motion.STAGGER + Motion.SCREEN).toFloat()
        val played = HashSet<String>()
    }
}

@Composable
fun rememberCascade(key: String): Cascade {
    val opening = LocalOpening.current
    // na abertura do Windows a fileira inteira já entra deslizando: as capas não se animam de novo
    val sliding = !opening.done && opening.entrance == Entrance.PANELS
    val cascade = remember(key) { Cascade(played = !Cascade.played.add(key) || Motion.reduced || sliding) }
    // atrás da abertura ninguém veria: espera ela sair da frente
    LaunchedEffect(cascade, opening.entering) { if (opening.entering) cascade.clock.animateTo(Cascade.END, Motion.linear(Cascade.END.toInt())) }
    return cascade
}

fun Modifier.cascade(cascade: Cascade, index: Int): Modifier = graphicsLayer {
    val start = index.coerceAtMost(Cascade.STEPS) * Motion.STAGGER
    val t = Motion.Curve.transform(((cascade.clock.value - start) / Motion.SCREEN).coerceIn(0f, 1f))
    alpha = t
    translationY = (1f - t) * 18.dp.toPx()
}

private val seenBadges = HashMap<String, String>()

/** O selo pula quando aparece ou muda; rolar a lista de volta até ele não conta. */
@Composable
fun Modifier.popOnce(id: String, value: String): Modifier {
    val scale = remember(id, value) { Animatable(if (seenBadges.put(id, value) == value || Motion.reduced) 1f else .3f) }
    LaunchedEffect(scale) { scale.animateTo(1f, Motion.Badge()) }
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** Capa que inclina com o mouse. Parado, ele chama o atalho da capa ([idle]). O toque não passa por aqui. */
@Stable
class Tilt {
    internal var at by mutableStateOf(Offset(.5f, .5f))
    internal var over by mutableStateOf(false)
    var idle by mutableStateOf(false)
        internal set
}

private const val MAX_TILT = 12f

@Composable
fun Modifier.tilt(state: Tilt): Modifier {
    val scope = rememberCoroutineScope()
    val x = animateFloatAsState(if (state.over) state.at.x - .5f else 0f, Motion.Tilt(), label = "Inclinação")
    val y = animateFloatAsState(if (state.over) state.at.y - .5f else 0f, Motion.Tilt(), label = "Inclinação")
    val glow = animateFloatAsState(if (state.over) 1f else 0f, Motion.fade(Motion.SHORTCUT), label = "Brilho")
    return pointerInput(state) {
        var wait: Job? = null
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull()?.takeIf { it.type == PointerType.Mouse } ?: continue
                when (e.type) {
                    PointerEventType.Enter, PointerEventType.Move -> {
                        state.over = true
                        state.at = Offset((c.position.x / size.width).coerceIn(0f, 1f), (c.position.y / size.height).coerceIn(0f, 1f))
                        wait?.cancel()
                        wait = scope.launch { delay(260); state.idle = true }
                    }
                    PointerEventType.Exit -> { wait?.cancel(); state.over = false; state.idle = false }
                }
            }
        }
    }.graphicsLayer {
        if (Motion.reduced) return@graphicsLayer
        cameraDistance = 14f
        rotationY = x.value * 2 * MAX_TILT
        rotationX = -y.value * 2 * MAX_TILT
    }.drawWithContent {
        drawContent()
        if (glow.value > 0f && !Motion.reduced) {
            val light = Offset((x.value + .5f) * size.width, (y.value + .5f) * size.height)
            drawRect(Brush.radialGradient(listOf(Color.White.copy(.3f * glow.value), Color.Transparent), light, size.width * .9f))
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Navegação

/** Indicador que estica até a aba nova: a borda da frente chega antes da de trás. Posições em número de abas. */
@Stable
class Stretch internal constructor(index: Int) {
    val start = Animatable(index.toFloat())
    val end = Animatable(index.toFloat())
}

@Composable
fun rememberStretch(index: Int): Stretch {
    val stretch = remember { Stretch(index) }
    LaunchedEffect(index) {
        val to = index.toFloat()
        val forward = to > (stretch.start.value + stretch.end.value) / 2
        launch { stretch.start.animateTo(to, if (forward) Motion.TabBack() else Motion.TabFront()) }
        launch { stretch.end.animateTo(to, if (forward) Motion.TabFront() else Motion.TabBack()) }
    }
    return stretch
}

// ---------------------------------------------------------------------------------------------------------------
// Nori

/** Nori balançando enquanto algo carrega. */
@Composable
fun SwayingNori(pose: Pose, modifier: Modifier, swaying: Boolean = true) {
    if (!swaying || Motion.reduced) { Nori(pose, modifier); return }
    val angle = rememberInfiniteTransition(label = "Nori").animateFloat(
        -9f, 9f, infiniteRepeatable(tween(Motion.SWAY / 2, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "Balanço",
    )
    Nori(pose, modifier.graphicsLayer { transformOrigin = TransformOrigin(.5f, .9f); rotationZ = angle.value })
}

/** Quanto a lista foi puxada, no tempo do app (o recolhimento padrão usa outra mola). */
@Stable
private class NoriPull : PullToRefreshState {
    private val pulled = Animatable(0f)
    override val distanceFraction get() = pulled.value
    override val isAnimating get() = pulled.isRunning
    override suspend fun animateToThreshold() { pulled.animateTo(1f, Motion.ease(Motion.PULL_BACK)) }
    override suspend fun animateToHidden() { pulled.animateTo(0f, Motion.ease(Motion.PULL_BACK)) }
    override suspend fun snapTo(targetValue: Float) { pulled.snapTo(targetValue) }
}

/** Puxar para atualizar com o Nori lendo no lugar do indicador padrão: segue o dedo e balança enquanto atualiza. */
@Composable
fun NoriRefresh(refreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val state = remember { NoriPull() }
    PullToRefreshBox(
        refreshing, onRefresh, modifier, state,
        indicator = {
            val shown by remember { derivedStateOf { state.distanceFraction > 0f } }
            if (shown || refreshing) Box(
                Modifier.align(Alignment.TopCenter).size(68.dp).graphicsLayer {
                    val f = state.distanceFraction
                    translationY = f.coerceAtMost(1.4f) * 84.dp.toPx() - size.height
                    alpha = (f * 2).coerceIn(0f, 1f)
                    rotationZ = if (refreshing) 0f else (f - 1f).coerceIn(-1f, .4f) * 16f
                }.clip(CircleShape).background(Surface2).semantics {
                    if (refreshing) { contentDescription = "Atualizando"; progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }
                },
                contentAlignment = Alignment.Center,
            ) { SwayingNori(Pose.READ, Modifier.size(58.dp), swaying = refreshing) }
        },
        content = content,
    )
}

// ---------------------------------------------------------------------------------------------------------------
// Carregando → resultado

/** O esqueleto sai por um corte diagonal que descobre o resultado. */
@Composable
fun SkeletonCut(done: Boolean, modifier: Modifier = Modifier, skeleton: @Composable () -> Unit, content: @Composable () -> Unit) {
    val cut = remember { Animatable(if (done) 1f else 0f) }
    LaunchedEffect(done) { if (done) cut.animateTo(1f, Motion.ease(Motion.CUT)) else cut.snapTo(0f) }
    val cutting by remember { derivedStateOf { cut.value < 1f } }
    Box(modifier) {
        if (done) Box(Modifier.drawWithContent {
            if (cut.value >= 1f) drawContent() else clipPath(diagonal(size, cut.value)) { this@drawWithContent.drawContent() }
        }) { content() }
        if (cutting) Box(Modifier.clearAndSetSemantics { }.drawWithContent {
            if (cut.value <= 0f) drawContent()
            else clipPath(diagonal(size, cut.value), androidx.compose.ui.graphics.ClipOp.Difference) { this@drawWithContent.drawContent() }
        }) { skeleton() }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Downloads

/** Folhas caindo numa caixa CBZ: uma por página baixada ([done] é o progresso real), com um intervalo mínimo entre elas. */
@Composable
fun LeafBox(done: Int, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(done)
    val leaves = remember { mutableStateListOf<Leaf>() }
    LaunchedEffect(Unit) {
        var dropped = current
        snapshotFlow { current }.collect { now ->
            // muitas de uma vez (capítulo que já estava pela metade): caem só as últimas
            dropped = maxOf(dropped, now - 6)
            while (dropped < now) {
                dropped++
                if (!Motion.reduced) {
                    val leaf = Leaf(dropped)
                    leaves += leaf
                    launch { try { leaf.fall.animateTo(1f, Motion.linear(Motion.LEAF)) } finally { leaves -= leaf } }
                }
                delay(Motion.LEAF_GAP.toLong())
            }
        }
    }
    val box = AccentLight
    val ink = Canvas
    Box(modifier.size(46.dp, 60.dp).clearAndSetSemantics { }, contentAlignment = Alignment.BottomCenter) {
        Drawing(Modifier.matchParentSize()) {
            val top = size.height - 26.dp.toPx()
            val sheet = Size(15.dp.toPx(), 20.dp.toPx())
            // a folha some ao passar da boca da caixa
            clipRect(bottom = top + 3.dp.toPx()) {
                leaves.forEach { leaf ->
                    val t = leaf.fall.value
                    val side = if (leaf.page % 2 == 0) 1f else -1f
                    val x = size.width / 2 + side * (1f - t) * 9.dp.toPx() * cos(t * PI.toFloat())
                    val y = -sheet.height + (top + sheet.height * 1.3f) * t * t
                    rotate(side * (1f - t) * 28f, Offset(x, y + sheet.height / 2)) {
                        drawRoundRect(Color(0xFFFFF8EF), Offset(x - sheet.width / 2, y), sheet, CornerRadius(1.5f.dp.toPx()), alpha = (t * 6).coerceAtMost(1f))
                    }
                }
            }
            val slope = 3.dp.toPx()
            drawPath(Path().apply { moveTo(0f, top); lineTo(size.width, top); lineTo(size.width - slope, size.height); lineTo(slope, size.height); close() }, box)
        }
        Text("CBZ", color = ink, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(bottom = 4.dp))
    }
}

private class Leaf(val page: Int) { val fall = Animatable(0f) }

// ---------------------------------------------------------------------------------------------------------------
// Favorito

/** Pontos de retícula que saem do coração. [burst] vai de 0 a 1; parado em 1 não desenha nada. */
fun Modifier.favoriteDots(burst: () -> Float, color: Color): Modifier = drawWithContent {
    drawContent()
    val t = burst()
    if (t <= 0f || t >= 1f) return@drawWithContent
    val out = Motion.Curve.transform(t)
    for (ring in 0..1) for (i in 0 until 10) {
        val angle = (i + ring * .5f) * 2 * PI.toFloat() / 10
        val far = (if (ring == 0) 24.dp else 16.dp).toPx() * out
        drawCircle(color, (if (ring == 0) 2.6f else 1.8f).dp.toPx() * (1f - t), center + Offset(cos(angle), sin(angle)) * far)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Histórico

/** Arrastar o item para o lado e soltar depois de 40% da largura remove. Antes disso ele volta. */
@Composable
fun SwipeToRemove(onRemove: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    val dragged by remember { derivedStateOf { offset.value != 0f } }
    val past by remember { derivedStateOf { offset.value.absoluteValue > width * .4f } }
    Box(
        modifier.fillMaxWidth().draggable(
            rememberDraggableState { d -> scope.launch { offset.snapTo(offset.value + d) } }, Orientation.Horizontal,
            onDragStopped = {
                if (offset.value.absoluteValue <= width * .4f) offset.animateTo(0f, Motion.Reorder())
                else {
                    offset.animateTo(if (offset.value > 0) width else -width, Motion.ease(Motion.EXIT))
                    onRemove()
                    // se o banco não aceitar, o item volta em vez de ficar escondido
                    delay(1200)
                    offset.animateTo(0f, Motion.Reorder())
                }
            },
        ),
    ) {
        if (dragged) Row(Modifier.matchParentSize().background(Accent.copy(alpha = if (past) .5f else .22f)).padding(horizontal = 24.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            val icon = @Composable { Icon(Icons.Outlined.DeleteOutline, null, tint = if (past) Color.White else AccentLight) }
            icon()
            Box(Modifier.weight(1f))
            icon()
        }
        Box(Modifier.drawWithContent { width = size.width; drawContent() }.graphicsLayer { translationX = offset.value }.background(Canvas)) { content() }
    }
}

/** Aviso com "Desfazer" e o tempo que resta. Some sozinho ([onDone]); o tempo não depende da velocidade das animações do sistema. */
@Composable
fun UndoBar(key: Any, text: String, onUndo: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val left = remember(key) { Animatable(1f) }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(key) { delay(Motion.UNDO.toLong()); done() }
    LaunchedEffect(key) { if (!Motion.reduced) left.animateTo(0f, Motion.linear(Motion.UNDO)) }
    Box(modifier.padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface2)) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, fontSize = 14.sp, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            TextButton(onUndo) { Text("Desfazer", color = AccentLight, fontWeight = FontWeight.Bold) }
        }
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp)
                .graphicsLayer { transformOrigin = TransformOrigin(0f, .5f); scaleX = left.value }.background(AccentLight),
        )
    }
}

/** Seleção que salta de um item para outro (posições medidas na tela). */
@Composable
fun rememberJump(target: Offset?): () -> Offset? {
    val spot = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        if (placed) spot.animateTo(target, Motion.Theme()) else { spot.snapTo(target); placed = true }
    }
    return { if (placed) spot.value else null }
}
