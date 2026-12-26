package com.mangaverse.mobile.ui

import com.mangaverse.mobile.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsNewTest {
    private val all = listOf("2.12.0", "2.11.0", "2.10.0", "2.9.0").map { VersionNotes(it, listOf("x")) }
    private fun shown(seen: String?, current: String, updated: Boolean) = WhatsNew.pending(all, seen, current, updated).map { it.version }

    @Test fun `mostra todas as versoes puladas, sem as futuras`() = assertEquals(listOf("2.11.0", "2.10.0"), shown("2.9.0", "2.11.0", true))
    @Test fun `instalacao nova nao mostra nada`() = assertEquals(emptyList<String>(), shown(null, "2.11.0", false))
    @Test fun `quem vem de versao sem registro ve so a atual`() = assertEquals(listOf("2.11.0"), shown(null, "2.11.0", true))
    @Test fun `mesma versao nao mostra de novo`() = assertEquals(emptyList<String>(), shown("2.11.0", "2.11.0", true))
    @Test fun `a versao atual tem novidades escritas`() = assertEquals(BuildConfig.VERSION_NAME, WhatsNew.versions.first().version)
}
