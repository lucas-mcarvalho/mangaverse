package com.mangaverse.mobile.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteReaderTest {
    @Test fun `o mesmo capitulo em enderecos diferentes`() {
        val path = "manga/one-piece/1202"
        listOf(
            "https://site.org/manga/one-piece/1202", "https://www.site.com/manga/one-piece/1202/",
            "https://site.org/Manga/One-Piece/1202?ref=x", "https://site.org/manga/one-piece/1202#pagina-3",
        ).forEach { assertEquals(path, chapterPath(it)) }
    }

    @Test fun `pagina de anuncio que leva o capitulo nos parametros nao conta como capitulo`() =
        assertEquals("jump/abc", chapterPath("https://parceiro.com/jump/abc?u=https://site.org/manga/one-piece/1203"))

    @Test fun `pagina inicial nao tem caminho`() = listOf("https://site.org", "https://site.org/").forEach { assertEquals("", chapterPath(it)) }

    @Test fun `reconhece o aviso de bloqueador do site`() {
        assertTrue(isBlockerNotice("\"Um passo para ler.\\nBloqueador detectado\\nDesative o bloqueador neste site\""))
        assertFalse("verificação humana", isBlockerNotice("Um passo para ler. Confirme que você é humano"))
        assertFalse("página ainda vazia", isBlockerNotice("\"\""))
    }

    @Test fun `so conta como lido no fim de uma pagina longa`() {
        assertTrue(reachedEnd(y = 28_500, screen = 1890, total = 30_000f))
        assertFalse(reachedEnd(y = 15_000, screen = 1890, total = 30_000f))
        assertFalse("tela de espera do site", reachedEnd(y = 2_000, screen = 1890, total = 3_890f))
    }

    @Test fun `capitulo curto conta como lido na ultima pagina, antes do rodape`() {
        assertTrue(reachedEnd(y = 12_050, screen = 1890, total = 16_670f))
        assertFalse(reachedEnd(y = 9_000, screen = 1890, total = 16_670f))
    }
}
