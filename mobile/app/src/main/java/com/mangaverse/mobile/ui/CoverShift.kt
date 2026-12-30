package com.mangaverse.mobile.ui

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay

/** Biblioteca: a mesma capa vai da grade para a lista e volta. Guarda onde cada capa estava no formato anterior. */
@Stable
class CoverShift {
    internal val spots = HashMap<Long, LayoutCoordinates>()
    internal var from: Map<Long, Rect> = emptyMap()

    /** Chamar logo antes de trocar de formato. */
    fun capture() {
        from = if (Motion.reduced) emptyMap() else spots.filterValues { it.isAttached }.mapValues { it.value.rectInRoot() }
    }

    /** Depois da troca: capas que só aparecem rolando não voam. */
    fun settle() { from = emptyMap() }
}

/** [cover] leva a capa do lugar antigo ao novo; [rest] é o quanto ela já chegou, para o texto aparecer junto. */
class Shifted(val cover: Modifier, val rest: () -> Float)

@Composable
fun rememberShifted(shift: CoverShift, id: Long, order: Int, switching: Boolean): Shifted {
    val start = remember { shift.from[id] }
    val t = remember { Animatable(if (switching && !Motion.reduced) 0f else 1f) }
    val here = remember { arrayOfNulls<LayoutCoordinates>(1) }
    LaunchedEffect(Unit) {
        if (t.value == 1f) return@LaunchedEffect
        delay(order.coerceIn(0, 20) * Motion.LAYOUT_STAGGER.toLong())
        t.animateTo(1f, Motion.Layout())
    }
    DisposableEffect(id) { onDispose { if (shift.spots[id] === here[0]) shift.spots.remove(id) } }
    val cover = Modifier.onPlaced { here[0] = it; shift.spots[id] = it }.graphicsLayer {
        val part = t.value
        val old = start
        val now = here[0]?.takeIf { it.isAttached }?.rectInRoot()
        if (part == 1f || old == null || now == null || now.width <= 0f) return@graphicsLayer
        val left = 1f - part
        transformOrigin = TransformOrigin(0f, 0f)
        translationX = (old.left - now.left) * left
        translationY = (old.top - now.top) * left
        scaleX = 1f + (old.width / now.width - 1f) * left
        scaleY = scaleX
    }
    return remember { Shifted(cover) { t.value.coerceIn(0f, 1f) } }
}

/** Itens que saíram da grade ao filtrar: encolhem e somem onde estavam, enquanto os outros já deslizam para o lugar novo. */
@Composable
fun <T : Any> LeavingItems(shown: List<T>, id: (T) -> Any, grid: LazyGridState, item: @Composable (T) -> Unit) {
    val before = remember { arrayOf<List<T>>(shown) }
    val leaving = remember(shown) {
        val stay = shown.mapTo(HashSet(), id)
        val gone = before[0].filter { id(it) !in stay }.associateBy(id)
        before[0] = shown
        // sem observar: a rolagem não pode refazer a tela
        val layout = Snapshot.withoutReadObservation { grid.layoutInfo }
        if (gone.isEmpty() || Motion.reduced) emptyList()
        else layout.visibleItemsInfo.mapNotNull { info -> gone[info.key]?.let { Leaving(it, info.offset.copy(y = info.offset.y + layout.beforeContentPadding), info.size) } }
    }
    if (leaving.isNotEmpty()) key(leaving) {
        val t = remember { Animatable(0f) }
        var over by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { t.animateTo(1f, Motion.ease(Motion.EXIT)); over = true }
        // as que já estavam meio escondidas não passam por cima dos filtros
        if (!over) Box(Modifier.fillMaxSize().clipToBounds()) { leaving.forEach { l ->
            val size = with(LocalDensity.current) { androidx.compose.ui.unit.DpSize(l.size.width.toDp(), l.size.height.toDp()) }
            Box(Modifier.offset { l.at }.size(size).clearAndSetSemantics { }.graphicsLayer {
                alpha = 1f - t.value
                scaleX = 1f - .35f * t.value
                scaleY = scaleX
            }) { item(l.item) }
        } }
    }
}

private class Leaving<T>(val item: T, val at: IntOffset, val size: IntSize)
