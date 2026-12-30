package com.mangaverse.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.dp
import com.mangaverse.mobile.ui.Entrance
import com.mangaverse.mobile.ui.LocalOpening
import com.mangaverse.mobile.ui.Motion
import com.mangaverse.mobile.ui.Opening
import com.mangaverse.mobile.ui.OpeningCover
import com.mangaverse.mobile.ui.OpeningGround
import com.mangaverse.mobile.ui.OpeningKind
import com.mangaverse.mobile.ui.OpeningNote
import com.mangaverse.mobile.ui.bookIn
import com.mangaverse.mobile.ui.drawBook
import com.mangaverse.mobile.ui.rectInRoot
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** Sem limite de espera: no Windows o que demora é a preparação do próprio app, e sem ela não há tela para mostrar. */
fun desktopOpening() = Opening(OpeningKind.BOOK, Motion.OPENING_INTRO, limit = null, entrance = Entrance.PANELS)

/** Lugar do livro no topo da barra lateral, para onde ele voa. */
private var home by mutableStateOf<Rect?>(null)

/** O livro da logo, parado, no topo da barra lateral. */
@Composable
fun SideBook() {
    val opening = LocalOpening.current
    Spacer(
        Modifier.size(38.dp, 36.dp).onPlaced { home = it.rectInRoot() }
            .drawBehind { if (opening.done || opening.still) drawBook(bookIn(Rect(Offset.Zero, size))) },
    )
}

/** A abertura na janela: o livro se abre no centro e, com o app pronto, voa até o lugar dele. */
@Composable
fun FlightOpening(opening: Opening, readMotion: suspend () -> Boolean) {
    if (opening.done) return
    val shown = remember { Animatable(0f) }
    val open = remember { Animatable(0f) }
    val panels = remember { listOf(Animatable(0f), Animatable(0f)) }
    val flight = remember { Animatable(0f) }
    val ground = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        try {
            Motion.reduced = readMotion()
            coroutineScope {
                if (opening.still) { shown.snapTo(1f); open.snapTo(1f); panels.forEach { it.snapTo(1f) } }
                else {
                    launch { shown.animateTo(1f, Motion.ease(Motion.TAP)) }
                    launch { open.animateTo(1f, Motion.BookWide()) }
                    panels.forEachIndexed { i, p -> launch { delay(Motion.TAP * (i + 1) / 2L); p.animateTo(1f, Motion.ease(Motion.EXIT)) } }
                }
                opening.awaitReveal()
                launch { opening.enter() }
                launch { ground.animateTo(0f, tween(Motion.FADE, easing = LinearEasing)) }
                if (!opening.still && home != null) flight.animateTo(1f, Motion.ease(Motion.FLIGHT)) else shown.animateTo(0f, tween(Motion.FADE, easing = LinearEasing))
            }
        } finally {
            opening.finish()
        }
    }
    OpeningCover(opening) {
        Canvas(Modifier.fillMaxSize()) { drawRect(OpeningGround, alpha = ground.value) }
        OpeningNote(opening, below = 66.dp)
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }) {
            val side = 132.dp.toPx()
            val center = Rect(Offset(size.width / 2 - side / 2, size.height / 2 - side / 2), Size(side, side))
            val t = flight.value
            val to = home ?: center
            // arco: sobe um pouco acima da reta entre o centro e a barra
            val way = to.center - center.center
            val at = center.center + way * t - Offset(0f, sin(PI.toFloat() * t) * minOf(way.getDistance() * .18f, 110.dp.toPx()))
            val box = Size(side + (to.width - side) * t, side + (to.height - side) * t)
            scale(.7f + .3f * shown.value, at) { drawBook(bookIn(Rect(at - Offset(box.width / 2, box.height / 2), box)), open.value, { panels[it].value }) }
        }
    }
}
