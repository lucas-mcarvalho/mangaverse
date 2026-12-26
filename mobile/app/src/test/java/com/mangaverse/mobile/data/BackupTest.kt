package com.mangaverse.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupTest {
    private fun roundTrip(data: BackupData): BackupData {
        val out = ByteArrayOutputStream()
        BackupCodec.write(data, out)
        return BackupCodec.read(ByteArrayInputStream(out.toByteArray()))
    }

    @Test
    fun `biblioteca, leitura e ajustes voltam iguais`() {
        val data = BackupData(
            createdAt = 123, appVersion = "2.10.0",
            prefs = mapOf(
                "reader" to BackupCodec.encodePrefs(mapOf("gap" to true, "bg" to "GRAY")),
                "notifications" to BackupCodec.encodePrefs(mapOf("interval_hours" to 12, "x" to 5L, "f" to 1.5f, "langs" to setOf("pt-BR", "all"))),
            ),
            manga = listOf(
                BackupManga(
                    7, -99L, "/obra/ação", "Título é ótimo", favorite = true, dateAdded = 10, memo = "{\"a\":1}",
                    chapters = listOf(BackupChapter("/c/1", "Cap. 1", number = 1.5f, read = true, lastRead = 55), BackupChapter("/c/2", "Cap. 2", lastPage = 3, pageCount = 20)),
                ),
            ),
        )
        assertEquals(data, roundTrip(data))
    }

    @Test
    fun `senhas e tokens ficam de fora`() {
        val p = BackupCodec.encodePrefs(mapOf("Password" to "x", "user_token" to "y", "senha" to "z", "quality" to "high"))
        assertEquals(setOf("quality"), p.keys)
    }

    @Test
    fun `modo de leitura acompanha o id novo do título`() {
        val ids = mapOf(7L to 1L)
        assertEquals("mode.1", BackupCodec.remapReaderKey("mode.7", ids))
        assertNull(BackupCodec.remapReaderKey("mode.8", ids))
        assertEquals("gap", BackupCodec.remapReaderKey("gap", ids))
    }

    @Test
    fun `arquivo errado ou de versão futura dá erro claro`() {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.read(ByteArrayInputStream("oi".toByteArray())) }
        assertThrows(IllegalArgumentException::class.java) { roundTrip(BackupData(format = 99)) }
    }
}
