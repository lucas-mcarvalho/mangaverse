package com.mangaverse.mobile.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Matrix
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Geometria da página que dobra (a mesma da web, em `lib/fold.ts`). A folha é virada por uma reta que varre a tela da borda
 * solta até a lombada: o que já passou da reta aparece refletido nela, como papel. As contas são feitas com a lombada à
 * esquerda e espelhadas no fim quando ela fica à direita (Dir. → Esq.).
 */
class FoldShape(
    /** Parte da folha que continua plana. */
    val front: List<Offset>,
    /** Parte levantada, antes de refletir, e a reflexão que a põe no lugar. */
    val lifted: List<Offset>,
    val reflect: Matrix,
    /** A parte levantada como aparece na tela. */
    val flap: List<Offset>,
    /** Ponto da dobra no meio da tela e inclinação dela, em graus. */
    val crease: Offset, val degrees: Float,
    /** Borda solta da folha, já virada. */
    val edge: Offset,
    /** Papel levantado, em pixels. */
    val width: Float,
    /** Força das sombras: somem no começo e no fim da virada. */
    val strength: Float,
)

private const val MAX_TILT = (13 * PI / 180).toFloat()

/** Parte do polígono em que [side] é ≥ 0. */
private fun cut(poly: List<Offset>, side: (Offset) -> Float): List<Offset> = buildList {
    poly.forEachIndexed { i, p ->
        val q = poly[(i + 1) % poly.size]
        val a = side(p)
        val b = side(q)
        if (a >= 0) add(p)
        if ((a > 0 && b < 0) || (a < 0 && b > 0)) add(p + (q - p) * (a / (a - b)))
    }
}

private fun Rect.corners() = listOf(topLeft, topRight, bottomRight, bottomLeft)
private fun mirror(r: Rect, w: Float) = Rect(w - r.right, r.top, w - r.left, r.bottom)

/** De onde até onde a reta anda, com a lombada à esquerda. */
fun foldSpan(w: Float, paper: Rect, rtl: Boolean): ClosedFloatingPointRange<Float> {
    val p = if (rtl) mirror(paper, w) else paper
    return (minOf(p.left / 2, w / 2) - 8f)..p.right
}

/** [t]: 0 = folha no lugar, 1 = virada. [paper]: contorno da folha na tela. [tilt]: de −1 a 1, por qual altura ela foi puxada. */
fun foldAt(t: Float, w: Float, h: Float, paper: Rect, rtl: Boolean, tilt: Float): FoldShape {
    val p = if (rtl) mirror(paper, w) else paper
    val span = foldSpan(w, paper, rtl)
    val x = span.endInclusive + (span.start - span.endInclusive) * t
    val a = tilt * MAX_TILT * sin(PI.toFloat() * t.coerceIn(0f, 1f))
    val cos = cos(a)
    val sin = sin(a)
    val side = { q: Offset -> (q.x - x) * cos + (q.y - h / 2) * sin }
    val flat = cut(Rect(0f, 0f, w, h).corners()) { -side(it) }
    val lifted = cut(p.corners(), side)

    val s = if (rtl) -1f else 1f
    fun real(q: Offset) = if (rtl) Offset(w - q.x, q.y) else q
    // reflexão na reta que passa por (px, h/2) com direção (dx, cos)
    val px = if (rtl) w - x else x
    val dx = -sin * s
    val ma = 2 * dx * dx - 1
    val mb = 2 * dx * cos
    val md = 2 * cos * cos - 1
    val reflect = Matrix().apply {
        this[0, 0] = ma
        this[0, 1] = mb
        this[1, 0] = mb
        this[1, 1] = md
        this[3, 0] = px - (ma * px + mb * h / 2)
        this[3, 1] = h / 2 - (mb * px + md * h / 2)
    }
    val back = lifted.map(::real)
    return FoldShape(
        front = flat.map(::real), lifted = back, reflect = reflect, flap = back.map(reflect::map),
        crease = Offset(px, h / 2), degrees = a * s * 180f / PI.toFloat(),
        edge = reflect.map(real(Offset(p.right, p.center.y))), width = (p.right - x).coerceAtLeast(0f),
        strength = minOf(1f, t * 8, (1 - t) * 8).coerceAtLeast(0f),
    )
}
