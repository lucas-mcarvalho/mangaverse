package com.mangaverse.mobile.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldTest {
    private val paper = Rect(50f, 0f, 350f, 600f)
    private fun List<Offset>.minX() = minOf { it.x }
    private fun List<Offset>.maxX() = maxOf { it.x }

    @Test fun `folha comeca inteira e termina toda virada`() {
        val start = foldAt(0f, 400f, 600f, paper, rtl = false, tilt = .5f)
        assertEquals("nada fora da folha é cortado", 350f, start.front.maxX(), .1f)
        assertEquals(0f, start.width, .1f)
        val end = foldAt(1f, 400f, 600f, paper, rtl = false, tilt = .5f)
        assertTrue("a folha virada fica à esquerda da página", end.flap.isEmpty() || end.flap.maxX() < paper.left)
        assertEquals("as sombras somem no fim", 0f, end.strength, .01f)
    }

    @Test fun `a parte levantada cai para o lado da lombada`() {
        val f = foldAt(.4f, 400f, 600f, paper, rtl = false, tilt = 0f)
        assertEquals(f.crease.x, f.flap.maxX(), .5f)
        assertEquals("o papel não estica ao dobrar", f.width, f.flap.maxX() - f.flap.minX(), .5f)
    }

    @Test fun `de direita para esquerda e o espelho`() {
        val mirrored = Rect(50f, 0f, 350f, 600f)
        val ltr = foldAt(.3f, 400f, 600f, paper, rtl = false, tilt = .8f)
        val rtl = foldAt(.3f, 400f, 600f, mirrored, rtl = true, tilt = .8f)
        assertEquals(400f - ltr.crease.x, rtl.crease.x, .1f)
        assertEquals("lombada à direita: a folha cai para a direita", 400f - ltr.edge.x, rtl.edge.x, .1f)
        assertEquals(ltr.edge.y, rtl.edge.y, .1f)
    }

    @Test fun `pagina encaixa na area sem esticar`() {
        assertEquals(Rect(100f, 0f, 500f, 600f), fitted(1.5f, Size(600f, 600f)))
        assertEquals(Rect(0f, 0f, 600f, 600f), fitted(null, Size(600f, 600f)))
    }
}
