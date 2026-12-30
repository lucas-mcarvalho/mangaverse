package com.mangaverse.mobile.reader

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas as Drawing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.mangaverse.mobile.ui.Accent
import com.mangaverse.mobile.ui.AccentLight
import com.mangaverse.mobile.ui.DisplayFace
import com.mangaverse.mobile.ui.Motion
import com.mangaverse.mobile.ui.Surface2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Quanto arrastar depois do fim para abrir o próximo capítulo. */
private const val NEXT_PULL = 96

/**
 * Arrasto além do fim do capítulo. Nos modos que rolam, ele vem do que a lista não usou ([connection]); na página que dobra,
 * do próprio dedo ([set]). Soltar cheio abre o próximo; antes disso, volta ao normal.
 */
@Stable
class NextPull(private val scope: CoroutineScope, private val density: Float) {
    private var px by mutableFloatStateOf(0f)
    private var pressed = false
    private var back: Job? = null
    var enabled = false
    var onOpen: () -> Unit = {}
    /** 0 a 1. */
    val progress: Float get() = (px / (NEXT_PULL * density)).coerceIn(0f, 1f)

    fun set(value: Float) {
        back?.cancel()
        px = if (enabled) value.coerceAtLeast(0f) else 0f
    }

    private fun release() {
        if (px <= 0f) return
        val full = progress >= 1f
        back?.cancel()
        back = scope.launch { animate(px, 0f, animationSpec = Motion.ease(Motion.SCREEN)) { v, _ -> px = v } }
        if (full && enabled) onOpen()
    }

    /** O dedo solto é lido aqui, e não na inércia da lista: a roda do mouse também rola, e ela não "solta". */
    fun Modifier.watchFinger() = pointerInput(this@NextPull) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pressed = true
            try {
                do { val e = awaitPointerEvent(PointerEventPass.Initial) } while (e.changes.any { it.pressed })
            } finally {
                pressed = false
                release()
            }
        }
    }

    /** [forward]: a parte do movimento que avança na leitura (a lista recebe deslocamento negativo ao avançar). */
    fun connection(forward: (Offset) -> Float, along: (Float) -> Offset) = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val d = forward(available)
            if (!pressed || px <= 0f || d >= 0f) return Offset.Zero
            val used = minOf(px, -d)
            px -= used
            return along(-used)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            val d = forward(available)
            if (!pressed || !enabled || d <= 0f) return Offset.Zero
            back?.cancel()
            px += d
            return along(d)
        }
    }
}

/** Anel com o número do próximo capítulo, que enche com o arrasto. */
@Composable
fun NextRing(pull: NextPull, label: String, modifier: Modifier) {
    val shown by remember(pull) { derivedStateOf { pull.progress > 0f } }
    val full by remember(pull) { derivedStateOf { pull.progress >= 1f } }
    if (!shown) return
    Column(
        modifier.clearAndSetSemantics { }.graphicsLayer { alpha = (pull.progress * 4).coerceAtMost(1f) },
        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            Drawing(Modifier.fillMaxSize().padding(3.dp)) {
                val line = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(if (full) Accent else Color.Black.copy(.7f))
                drawCircle(Color.White.copy(.25f), style = line)
                drawArc(AccentLight, -90f, 360f * pull.progress, false, style = line)
            }
            Text(label, color = Color.White, fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontSize = if (label.length > 4) 16.sp else 24.sp, maxLines = 1)
        }
        Text(
            if (full) "Solte para abrir" else "Continue arrastando", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(.75f)).padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

/**
 * Miniatura que acompanha o dedo na barra de páginas, um pouco atrás dele. Só busca a página quando o dedo para um instante:
 * arrastar de ponta a ponta não baixa o capítulo. [fraction]: posição do dedo na barra, da esquerda para a direita.
 */
@Composable
fun PageThumb(pages: List<Any>, page: Int, fraction: Float, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val at by animateFloatAsState(fraction, Motion.linear(Motion.THUMB_LAG), label = "Miniatura")
    var ready by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(page) { delay(Motion.THUMB_LOAD.toLong()); ready = page }
    Box(
        modifier.clearAndSetSemantics { }.layout { m, limits ->
            val p = m.measure(limits.copy(minWidth = 0, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
            val handle = 10.dp.roundToPx()
            layout(limits.maxWidth, 0) { p.placeWithLayer((handle + (limits.maxWidth - 2 * handle) * at).toInt() - p.width / 2, -p.height - 34.dp.roundToPx()) }
        }.size(84.dp, 126.dp).clip(RoundedCornerShape(8.dp)).background(Surface2).border(2.dp, AccentLight, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text("${page + 1}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 22.sp)
        val model = pages.getOrNull(page)
        if (ready == page && model != null) {
            val request = remember(page) { ImageRequest.Builder(ctx).data(model).size(252, 378).memoryCacheKey("mini:$page:${model.hashCode()}").build() }
            AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}
