package com.mangaverse.mobile.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Tempos (em ms), curva e molas de todas as animações do app. As telas usam estes valores em vez de definir os próprios. */
object Motion {
    const val TAP = 120
    const val FADE = 120
    const val SCREEN = 240
    const val COVER = 360
    const val TURN = 520
    /** Resto da virada depois que o dedo solta a página. */
    const val TURN_RELEASE = 280
    const val CONTROLS = 200
    /** Entre uma capa e a seguinte: na cascata do Início e na troca entre grade e lista. */
    const val STAGGER = 40
    const val LAYOUT_STAGGER = 20
    const val SPOTLIGHT = 440
    const val TINT = 500
    const val EXIT = 180
    const val PULL_BACK = 300
    const val SHORTCUT = 180
    /** Quanto a capa espera a página do título antes de desistir do voo. */
    const val COVER_WAIT = 1500
    const val PANEL = 360
    const val CURTAIN = 260
    const val THUMB_LAG = 60
    /** Parada do dedo antes de buscar a miniatura da página. */
    const val THUMB_LOAD = 160
    const val SWAY = 800
    const val CUT = 260
    const val RING = 180
    const val LEAF = 520
    const val LEAF_GAP = 80
    const val UNDO = 5000
    const val THEME = 480

    // Abertura
    /** Depois disso o Nori diz o que está carregando. */
    const val OPENING_WAIT = 1500
    /** No celular, entra no app mesmo sem estar tudo pronto. */
    const val OPENING_LIMIT = 8000
    /** O ícone cresce até virar a tela. */
    const val OPENING_GROW = 360
    /** O mínimo antes de revelar, para o livro ser visto. */
    const val OPENING_INTRO = 240
    const val BOOK_CLOSE = 110
    const val PAGES = 210
    const val DOORS = 275
    const val BLOCK_STAGGER = 25
    /** Aviso que some sozinho. */
    const val NOTICE = 5000

    // Abertura no Windows
    const val FLIGHT = 360
    const val PANEL_STAGGER = 40

    val Curve = CubicBezierEasing(.2f, .78f, .22f, 1f)

    /** Mola: amortecimento / rigidez. */
    class Bounce(private val damping: Float, private val stiffness: Float) {
        operator fun <T> invoke(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(damping, stiffness)
    }

    val TabFront = Bounce(.86f, 700f)
    val TabBack = Bounce(.86f, 190f)
    val Reorder = Bounce(.8f, 300f)
    val Layout = Bounce(.85f, 300f)
    val Badge = Bounce(.45f, 480f)
    val Favorite = Bounce(.42f, 420f)
    val Zoom = Bounce(.8f, 260f)
    val Theme = Bounce(.65f, 200f)
    val Book = Bounce(.55f, 260f)
    val BookWide = Bounce(.55f, 230f)
    val Tilt = Bounce(.8f, 380f)

    /** Animações desligadas no sistema: nada se desloca. Quem lê a opção é o `MainActivity` (no Windows, o `Main.kt`). */
    var reduced by mutableStateOf(false)

    fun <T> ease(ms: Int, delay: Int = 0): FiniteAnimationSpec<T> = if (reduced) snap() else tween(ms, delay, Curve)
    fun <T> linear(ms: Int): FiniteAnimationSpec<T> = if (reduced) snap() else tween(ms, easing = LinearEasing)
    /** Só transparência: a única animação que continua, curta, com o movimento reduzido. */
    fun <T> fade(ms: Int = FADE): FiniteAnimationSpec<T> = tween(if (reduced) minOf(ms, FADE) else ms, easing = LinearEasing)
}
