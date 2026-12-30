package com.mangaverse.mobile.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanelsTest {
    private val w = 400
    private val h = 600

    /** Página branca com quadros cinza: uma faixa em cima, dois quadros no meio e uma faixa embaixo. */
    private fun page(vararg boxes: IntArray) = IntArray(w * h) { 255 }.also { px ->
        for ((x0, y0, x1, y1) in boxes) for (y in y0 until y1) for (x in x0 until x1) px[y * w + x] = 90
    }
    private val top = intArrayOf(20, 20, 380, 180)
    private val left = intArrayOf(20, 200, 190, 380)
    private val right = intArrayOf(210, 200, 380, 380)
    private val bottom = intArrayOf(20, 400, 380, 580)

    @Test fun `quadros saem na ordem de leitura`() {
        val px = page(top, left, right, bottom)
        val ltr = panelsOf(px, w, h, rtl = false)!!
        assertEquals(4, ltr.size)
        assertEquals(20f / w, ltr[1].left, .01f)
        val rtl = panelsOf(px, w, h, rtl = true)!!
        assertEquals("no mangá, o da direita vem primeiro", 210f / w, rtl[1].left, .01f)
        assertEquals(ltr[3], rtl[3])
    }

    @Test fun `quadro so com contorno conta inteiro`() {
        val px = page(top, bottom)
        // contorno de 2 px em volta de um quadro branco
        for (x in 20 until 380) for (d in 0..1) { px[(200 + d) * w + x] = 0; px[(378 + d) * w + x] = 0 }
        for (y in 200 until 380) for (d in 0..1) { px[y * w + 20 + d] = 0; px[y * w + 378 + d] = 0 }
        val panels = panelsOf(px, w, h, rtl = false)!!
        assertEquals(3, panels.size)
        assertEquals(180f / h, panels[1].height, .01f)
    }

    @Test fun `sem calha a pagina aparece inteira`() {
        assertNull("página de um desenho só", panelsOf(page(intArrayOf(0, 0, w, h)), w, h, rtl = false))
        assertNull("um quadro só", panelsOf(page(intArrayOf(20, 20, 380, 580)), w, h, rtl = false))
        assertNull("página em branco", panelsOf(page(), w, h, rtl = false))
    }
}
