package com.mangaverse.mobile.reader

import android.content.Context
import androidx.compose.ui.geometry.Rect
import com.mangaverse.mobile.ui.pixels
import com.mangaverse.mobile.ui.smallImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/*
 * Acha os quadros de uma página pelas calhas: as faixas lisas, da cor da margem, que separam um quadro do outro. A página é
 * cortada em tiras na horizontal, cada tira na vertical, e assim por diante até não haver mais calha (como na web, em
 * `lib/panels.ts`).
 */

/** Lado maior da cópia analisada: basta para as calhas e leva poucos milissegundos. */
private const val SIDE = 640
private const val TOLERANCE = 28
private const val MIN_SIDE = .09f
private const val MIN_AREA = .015f
private const val MAX_DEPTH = 5

/** Quadros das páginas de um capítulo, guardados depois da primeira vez. */
class PanelFinder(private val context: Context, private val pages: List<Any>) {
    private class Found(val rtl: Boolean, val panels: List<Rect>?)
    private val cache = HashMap<Int, Found>()

    /** Em frações da página (0 a 1), na ordem de leitura; `null` = sem quadros reconhecíveis, mostre a página inteira. */
    suspend fun of(page: Int, rtl: Boolean): List<Rect>? {
        cache[page]?.takeIf { it.rtl == rtl }?.let { return it.panels }
        val image = smallImage(context, pages.getOrNull(page) ?: return null, SIDE) ?: return null
        val panels = withContext(Dispatchers.Default) {
            if (image.height > image.width * TALL_RATIO) null else panelsOf(luma(image.pixels()), image.width, image.height, rtl)
        }
        cache[page] = Found(rtl, panels)
        return panels
    }
}

private fun luma(pixels: IntArray) = IntArray(pixels.size) { i ->
    val p = pixels[i]
    ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8
}

internal fun panelsOf(luma: IntArray, w: Int, h: Int, rtl: Boolean): List<Rect>? {
    val paper = marginColor(luma, w, h) ?: return null
    fun ink(x: Int, y: Int) = abs(luma[y * w + x] - paper) > TOLERANCE
    val gap = maxOf(2, Math.round(maxOf(w, h) * .006f))
    class Box(val x0: Int, val y0: Int, val x1: Int, val y1: Int)
    val found = ArrayList<Box>()

    /** Trechos com desenho ao longo de um eixo; o que fica entre eles é calha. */
    fun runs(b: Box, rows: Boolean): List<IntRange> {
        val from = if (rows) b.y0 else b.x0
        val to = if (rows) b.y1 else b.x1
        val a = if (rows) b.x0 else b.y0
        val z = if (rows) b.x1 else b.y1
        val allowed = ((z - a) * .004f).toInt() // poeira não fecha a calha, mas as duas bordas de um quadro vazio sim
        val out = ArrayList<IntRange>()
        var start = -1
        var blank = 0
        for (i in from until to) {
            var n = 0
            var j = a
            while (j < z && n <= allowed) { if (if (rows) ink(j, i) else ink(i, j)) n++; j++ }
            if (n > allowed) {
                if (start < 0) start = i
                blank = 0
            } else if (start >= 0 && ++blank >= gap) {
                out += start until i - blank + 1
                start = -1
            }
        }
        if (start >= 0) out += start until to - blank
        return out
    }

    fun split(b: Box, rows: Boolean, depth: Int, stuck: Boolean) {
        val parts = runs(b, rows).let { if (!rows && rtl) it.reversed() else it }
        val done = parts.size == 1 && stuck
        for (r in parts) {
            val part = if (rows) Box(b.x0, r.first, b.x1, r.last + 1) else Box(r.first, b.y0, r.last + 1, b.y1)
            if (done || depth >= MAX_DEPTH) found += part else split(part, !rows, depth + 1, parts.size == 1)
        }
    }
    split(Box(0, 0, w, h), true, 0, false)

    val panels = found.map { Rect(it.x0 / w.toFloat(), it.y0 / h.toFloat(), it.x1 / w.toFloat(), it.y1 / h.toFloat()) }
        .filter { it.width >= MIN_SIDE && it.height >= MIN_SIDE * .6f && it.width * it.height >= MIN_AREA }
    // um quadro só é a própria página; muitos pedacinhos são desenho solto, não quadros
    return panels.takeIf { it.size in 2..16 && it.sumOf { p -> (p.width * p.height).toDouble() } > .3 }
}

/** Cor da margem: a mais comum na borda da página, se dominar a borda. */
private fun marginColor(luma: IntArray, w: Int, h: Int): Int? {
    val bins = IntArray(16)
    var total = 0
    fun add(i: Int) { bins[luma[i] shr 4]++; total++ }
    for (x in 0 until w) { add(x); add((h - 1) * w + x) }
    for (y in 0 until h) { add(y * w); add(y * w + w - 1) }
    val best = bins.indices.maxBy { bins[it] }
    val near = bins[best] + (bins.getOrNull(best - 1) ?: 0) + (bins.getOrNull(best + 1) ?: 0)
    return when {
        near < total * .45f -> null
        best == 15 -> 255
        best == 0 -> 0
        else -> best * 16 + 8
    }
}
