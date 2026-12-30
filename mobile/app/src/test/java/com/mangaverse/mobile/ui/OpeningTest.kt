package com.mangaverse.mobile.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningTest {
    private val intro = Motion.OPENING_INTRO
    private val limit = Motion.OPENING_LIMIT

    @Test fun `abertura so com o app fechado`() {
        assertEquals(OpeningKind.BOOK, openingKind(inMemory = false, restored = false, fromNotification = false))
        assertEquals("ainda na memória", OpeningKind.NONE, openingKind(inMemory = true, restored = false, fromNotification = false))
        assertEquals("na memória, por uma notificação", OpeningKind.NONE, openingKind(inMemory = true, restored = false, fromNotification = true))
        assertEquals("tela girada ou restaurada", OpeningKind.NONE, openingKind(inMemory = false, restored = true, fromNotification = false))
        assertEquals("notificação com o app fechado", OpeningKind.FADE, openingKind(inMemory = false, restored = false, fromNotification = true))
    }

    @Test fun `pronto antes pula direto para a revelacao`() {
        assertEquals(OpeningStep.SHOW, openingStep(0, ready = true, intro = intro, limit = limit))
        assertEquals(OpeningStep.REVEAL, openingStep(intro.toLong(), ready = true, intro = intro, limit = limit))
        assertEquals("fade não tem mínimo", OpeningStep.REVEAL, openingStep(0, ready = true, intro = 0, limit = limit))
        assertTrue("pronto desde o começo: no máximo 1 s", intro + Motion.PAGES + Motion.DOORS <= 1000)
        assertTrue("no Windows também", Motion.OPENING_INTRO + Motion.FLIGHT <= 1000)
    }

    @Test fun `so revela quando esta pronto, com o Nori na espera longa`() {
        assertEquals(OpeningStep.SHOW, openingStep(1499, ready = false, intro = intro, limit = limit))
        assertEquals(OpeningStep.WAIT, openingStep(1500, ready = false, intro = intro, limit = limit))
        assertEquals("ficou pronto durante a espera", OpeningStep.REVEAL, openingStep(1600, ready = true, intro = intro, limit = limit))
        assertEquals(OpeningStep.WAIT, openingStep(7999, ready = false, intro = intro, limit = limit))
        assertEquals("celular: entra mesmo assim", OpeningStep.REVEAL, openingStep(8000, ready = false, intro = intro, limit = limit))
        assertEquals("Windows: continua esperando", OpeningStep.WAIT, openingStep(60_000, ready = false, intro = intro, limit = null))
    }

    @Test fun `o texto diz o que falta de verdade`() {
        val o = Opening(OpeningKind.BOOK)
        assertEquals("Abrindo sua biblioteca", o.loading)
        o.library = true
        assertEquals("Preparando as fontes", o.loading)
    }

    @Test fun `avisos um de cada vez e na ordem`() {
        assertEquals("nada durante a abertura", Notice.NONE, nextNotice(opened = false, welcome = true, inGuide = false, news = true, askPermission = true))
        assertEquals(Notice.WELCOME, nextNotice(opened = true, welcome = true, inGuide = false, news = true, askPermission = true))
        assertEquals("o guia fica sozinho", Notice.NONE, nextNotice(opened = true, welcome = false, inGuide = true, news = true, askPermission = true))
        assertEquals(Notice.NEWS, nextNotice(opened = true, welcome = false, inGuide = false, news = true, askPermission = true))
        assertEquals(Notice.PERMISSION, nextNotice(opened = true, welcome = false, inGuide = false, news = false, askPermission = true))
        assertEquals(Notice.UPDATE, nextNotice(opened = true, welcome = false, inGuide = false, news = false))
    }

    @Test fun `livro cabe no lugar dele`() {
        val place = bookIn(Rect(10f, 10f, 56f, 53f))
        assertEquals("46 unidades de largura em 46 px", 108f, place.width, .01f)
        assertEquals(10f, place.left + 31f, .01f)
        assertEquals(10f, place.top + 33f, .01f)
    }
}
