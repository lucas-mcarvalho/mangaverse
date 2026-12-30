package com.mangaverse.mobile.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.absoluteValue
import kotlin.math.cos
import kotlin.math.sin

/*
 * O livro da logo, com as duas páginas separadas para girar na lombada. As medidas são as de `ic_launcher_foreground.xml`
 * (108 × 108), para a abertura continuar exatamente do ícone que o Android mostra. Só desenho do Compose: serve ao celular
 * e ao Windows.
 */

/** Cores da logo: não mudam com o tema. */
val BookGround = Color(0xFF161D2B)
val BookCoral = Color(0xFFFF705C)
/** Fundo da janela antes de o app desenhar (`canvas` em `themes.xml`). */
val OpeningGround = Color(0xFF0C1019)

private const val VIEW = 108f
private const val SPINE = 54f
/** Contorno do livro dentro dos 108 × 108. */
private val BOOK = Rect(31f, 33f, 77f, 76f)

/** Página da esquerda: topo (curva), lado de fora, base (curva). A da direita é o espelho. */
private val PAGE = listOf(
    Offset(52f, 38f), Offset(46f, 34f), Offset(38f, 33f), Offset(31f, 34f),
    Offset(31f, 72f), Offset(38f, 71f), Offset(46f, 72f), Offset(52f, 76f),
)
private val PANELS = listOf(
    listOf(Offset(35f, 42f), Offset(48f, 42f), Offset(48f, 54f), Offset(35f, 54f)),
    listOf(Offset(35f, 57f), Offset(48f, 58f), Offset(48f, 68f), Offset(35f, 67f)),
)

/** Onde ficam os 108 × 108 para o livro caber em [box], centralizado. */
fun bookIn(box: Rect): Rect {
    val unit = minOf(box.width / BOOK.width, box.height / BOOK.height)
    return Rect(box.center - BOOK.center * unit, Size(VIEW * unit, VIEW * unit))
}

/**
 * [place]: os 108 × 108 na tela. [open]: 0 fechado, 1 aberto como na logo. [panel]: quanto cada um dos dois quadros já apareceu.
 * [grow]: as páginas saem do livro (0) e ocupam cada uma metade da tela (1). [doors]: abrem para fora, presas nas laterais.
 */
fun DrawScope.drawBook(place: Rect, open: Float = 1f, panel: (Int) -> Float = { 1f }, grow: Float = 0f, doors: Float = 0f) {
    val unit = place.width / VIEW
    val fold = (1f - open) * QUARTER * .98f
    val swing = doors * QUARTER

    /** Do livro para a tela, para a página do lado [s] (−1 esquerda, 1 direita). */
    fun map(p: Offset, s: Float): Offset {
        // na lombada: o lado de fora vem para a frente quando o livro fecha
        val d = (SPINE - p.x) * unit
        val near = PERSPECTIVE * unit / (PERSPECTIVE * unit - d * sin(fold))
        val spine = place.left + SPINE * unit
        val middle = place.top + BOOK.center.y * unit
        val inBook = Offset(spine + s * d * cos(fold) * near, middle + (place.top + p.y * unit - middle) * near)
        if (grow <= 0f) return inBook
        // meia tela: a mesma posição, relativa à página
        val u = ((52f - p.x) / 21f).coerceIn(0f, 1f)
        val v = if (p in PAGE) (if (p.y < 55f) 0f else 1f) else ((p.y - 34f) / 42f)
        val half = size.width / 2
        val full = Offset(half + s * u * half, v * size.height)
        val at = lerp(inBook, full, grow)
        if (doors <= 0f) return at
        val hinge = if (s < 0) 0f else size.width
        val reach = (at.x - hinge).absoluteValue
        val close = size.width * 1.6f / (size.width * 1.6f - reach * sin(swing))
        return Offset(hinge - s * reach * cos(swing) * close, size.height / 2 + (at.y - size.height / 2) * close)
    }

    if (doors > 0f && doors < 1f) for (s in listOf(-1f, 1f)) {
        // sombra da porta no app, logo depois da borda dela (antes das duas portas, para não cair sobre a outra)
        val edge = map(PAGE[0], s).x
        val far = edge - s * 64.dp.toPx()
        drawRect(
            Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .5f * (1f - doors)), Color.Transparent), edge, far),
            Offset(minOf(edge, far), 0f), Size((far - edge).absoluteValue, size.height),
        )
    }
    for (s in listOf(-1f, 1f)) {
        val q = PAGE.map { map(it, s) }
        val page = Path().apply {
            moveTo(q[0].x, q[0].y)
            cubicTo(q[1].x, q[1].y, q[2].x, q[2].y, q[3].x, q[3].y)
            lineTo(q[4].x, q[4].y)
            cubicTo(q[5].x, q[5].y, q[6].x, q[6].y, q[7].x, q[7].y)
            close()
        }
        drawPath(page, if (s < 0) Color.White else BookCoral)
        if (s < 0) PANELS.forEachIndexed { i, corners ->
            val shown = panel(i)
            if (shown <= 0f) return@forEachIndexed
            val center = (corners[0] + corners[2]) / 2f
            val c = corners.map { map(center + (it - center) * shown, s) }
            drawPath(Path().apply { moveTo(c[0].x, c[0].y); c.drop(1).forEach { lineTo(it.x, it.y) }; close() }, BookGround, alpha = shown.coerceIn(0f, 1f))
        }
        // luz: a página escurece conforme sai de frente, mais a da direita
        val turned = maxOf(sin(fold).absoluteValue, sin(swing))
        if (turned > .01f) drawPath(page, Color.Black, alpha = turned * if (s < 0) .28f else .42f)
    }
}

private const val QUARTER = (PI / 2).toFloat()
private const val PERSPECTIVE = 110f
