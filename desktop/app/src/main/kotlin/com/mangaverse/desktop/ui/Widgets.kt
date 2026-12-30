package com.mangaverse.desktop.ui

import com.mangaverse.mobile.ui.Motion
import androidx.compose.foundation.pager.PagerState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import com.mangaverse.mobile.ui.AccentLight
import kotlinx.coroutines.launch

/** Letra dos títulos; no celular vem do Android. Roboto Condensed (Apache 2.0). */
val CONDENSED: FontFamily = FontFamily(Font("font/RobotoCondensed-Bold.ttf", FontWeight.Bold))

@Composable
private fun scrollbar() = ScrollbarStyle(
    minimalHeight = 40.dp, thickness = 8.dp, shape = RoundedCornerShape(4.dp), hoverDurationMillis = 200,
    unhoverColor = Color.White.copy(alpha = .16f), hoverColor = AccentLight.copy(alpha = .8f),
)

@Composable
private fun BoxScope.Bar(content: @Composable (Modifier) -> Unit) =
    Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) { content(Modifier.fillMaxHeight().padding(vertical = 2.dp, horizontal = 2.dp)) }

/** A lista de sempre, com barra de rolagem. */
@Composable
fun LazyColumn(
    modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false, verticalArrangement: Arrangement.Vertical = if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start, flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true, content: LazyListScope.() -> Unit,
) {
    Box(modifier, propagateMinConstraints = true) {
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier, state, contentPadding, reverseLayout, verticalArrangement, horizontalAlignment, flingBehavior, userScrollEnabled, content = content,
        )
        if (state.canScrollForward || state.canScrollBackward) Bar { VerticalScrollbar(rememberScrollbarAdapter(state), it, style = scrollbar()) }
    }
}

@Composable
fun LazyVerticalGrid(
    columns: GridCells, modifier: Modifier = Modifier, state: LazyGridState = rememberLazyGridState(), contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top, horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyGridScope.() -> Unit,
) {
    Box(modifier, propagateMinConstraints = true) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns, Modifier, state, contentPadding, verticalArrangement = verticalArrangement, horizontalArrangement = horizontalArrangement, content = content,
        )
        if (state.canScrollForward || state.canScrollBackward) Bar { VerticalScrollbar(rememberScrollbarAdapter(state), it, style = scrollbar()) }
    }
}

/** Fileira que anda arrastando com o mouse, com Shift + roda ou pelas setas que aparecem ao passar o mouse. */
@Composable
fun LazyRow(
    modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false, horizontalArrangement: Arrangement.Horizontal = if (!reverseLayout) Arrangement.Start else Arrangement.End,
    verticalAlignment: Alignment.Vertical = Alignment.Top, flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true, content: LazyListScope.() -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Box(modifier.hoverable(hover)) {
        androidx.compose.foundation.lazy.LazyRow(
            Modifier.mouseDrag(state), state, contentPadding, reverseLayout, horizontalArrangement, verticalAlignment, flingBehavior, userScrollEnabled, content = content,
        )
        Arrow(hovered && state.canScrollBackward, false, state, Alignment.CenterStart)
        Arrow(hovered && state.canScrollForward, true, state, Alignment.CenterEnd)
    }
}

@Composable
private fun BoxScope.Arrow(visible: Boolean, forward: Boolean, state: LazyListState, side: Alignment) {
    val scope = rememberCoroutineScope()
    Box(Modifier.matchParentSize().wrapContentWidth(if (forward) Alignment.End else Alignment.Start), contentAlignment = side) {
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.padding(6.dp).size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = .72f)).clickable {
                    val page = state.layoutInfo.viewportSize.width * .8f
                    scope.launch { state.animateScrollBy(if (forward) page else -page) }
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (forward) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    if (forward) "Ver mais" else "Voltar", tint = Color.White,
                )
            }
        }
    }
}

/** No PC, arrastar com o botão do mouse não rola listas: aqui passa a rolar. */
fun Modifier.mouseDrag(state: ScrollableState): Modifier = composed {
    val scope = rememberCoroutineScope()
    draggable(rememberDraggableState { state.dispatchRawDelta(-it) }, Orientation.Horizontal, onDragStopped = { v -> scope.launch { state.animateScrollBy(-v * .18f) } })
}

fun Modifier.horizontalScroll(state: ScrollState): Modifier = mouseDrag(state).foundationHorizontal(state)

/** Destaque do Início: arrastar com o mouse troca a capa, como o dedo no celular. */
fun pagerDrag(pager: PagerState): Modifier = Modifier.composed {
    val scope = rememberCoroutineScope()
    draggable(rememberDraggableState { pager.dispatchRawDelta(-it) }, Orientation.Horizontal, onDragStopped = { v ->
        val moved = pager.currentPage + pager.currentPageOffsetFraction - pager.settledPage
        val step = when {
            moved > .15f || v < -900f -> 1
            moved < -.15f || v > 900f -> -1
            else -> 0
        }
        scope.launch { pager.animateScrollToPage((pager.settledPage + step).coerceIn(0, pager.pageCount - 1), animationSpec = Motion.ease(Motion.SPOTLIGHT)) }
    })
}
