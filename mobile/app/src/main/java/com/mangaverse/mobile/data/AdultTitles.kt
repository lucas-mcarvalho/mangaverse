package com.mangaverse.mobile.data

import com.mangaverse.mobile.App
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import java.util.Locale

/**
 * Reconhece títulos +18 (hentai etc.) pelos gêneros e pelo nome. Mesmas regras do servidor (AdultTitles.java).
 * "Ecchi" e "Mature" não contam: são comuns em títulos que não são adultos.
 */
object AdultRules {
    private val DIACRITICS = Regex("\\p{M}+")
    private val ADULT_GENRES = setOf(
        "hentai", "adulto", "adulta", "adult", "adults only", "conteudo adulto", "adult content", "+18", "18+", "r18", "r-18",
        "smut", "erotico", "erotica", "erotic", "ero", "porno", "pornografico", "pornografia", "porn", "sexo", "sexual",
        "nsfw", "explicito", "explicit",
    )
    private val ADULT_GENRE_PARTS = Regex("hentai|\\+18|18\\+|\\bporn|\\bsmut\\b|\\berot|\\bnsfw\\b|sexo explicito|conteudo adulto")
    private val ADULT_TITLE = Regex("\\bhentai\\b|\\bporn|\\bxxx\\b|\\+18|\\b18\\+|\\bnsfw\\b", RegexOption.IGNORE_CASE)

    private fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFKD).replace(DIACRITICS, "").lowercase(Locale.ROOT).trim()

    /** Algum gênero (lista separada por vírgula, como no SManga) indica conteúdo adulto. */
    fun adultGenres(genre: String?): Boolean =
        !genre.isNullOrBlank() && genre.split(',', ';', '|').map { normalize(it) }.filter { it.isNotEmpty() }
            .any { it in ADULT_GENRES || ADULT_GENRE_PARTS.containsMatchIn(it) }

    fun adultTitle(title: String?): Boolean = !title.isNullOrBlank() && ADULT_TITLE.containsMatchIn(title)

    fun isAdult(title: String?, genre: String?): Boolean = adultTitle(title) || adultGenres(genre)
}

/**
 * Filtro +18 por título. Com o modo +18 desligado, as extensões só de conteúdo adulto já ficam escondidas; este filtro
 * cuida das fontes comuns que misturam alguns títulos adultos ("MIXED", ex.: Nexus Mangás): cada título delas é
 * conferido pelos detalhes (gêneros) antes de aparecer nas listas. O veredito fica salvo no banco, então cada título só é
 * conferido uma vez.
 */
class AdultFilter(private val app: App) {

    private val gate = Semaphore(CONCURRENCY)

    /**
     * Títulos de [source] que podem aparecer. [verify]: conferir pelos detalhes os títulos ainda sem veredito (listas
     * do Início e do Explorar); sem ele (pesquisa), só o que já é conhecido e o nome/gêneros da própria lista.
     */
    suspend fun filter(source: CatalogueSource, mangas: List<SManga>, verify: Boolean = true): List<SManga> {
        if (app.extensions.adultMode || mangas.isEmpty()) return mangas
        val cheap = mangas.filterNot { AdultRules.isAdult(it.title, it.genre) }
        if (!app.extensions.isMixed(source.id)) return cheap
        val known = app.db.titleRatings(source.id, cheap.map { it.url })
        val unknown = cheap.filter { it.url !in known }
        val checked = if (verify && unknown.isNotEmpty()) check(source, unknown) else emptyMap()
        return cheap.filter { m ->
            when (known[m.url] ?: checked[m.url]) {
                true -> false
                false -> true
                // sem veredito: na pesquisa aparece; nas listas, só se a conferência falhou por erro da fonte
                null -> !verify || m.url in failed
            }
        }
    }

    /** Erros da fonte ao abrir os detalhes (não dá para conferir: o título aparece, mas sem guardar veredito). */
    private val failed = java.util.Collections.synchronizedSet(HashSet<String>())

    private suspend fun check(source: CatalogueSource, mangas: List<SManga>): Map<String, Boolean> = coroutineScope {
        val deadline = System.currentTimeMillis() + TOTAL_TIMEOUT_MS
        mangas.map { m ->
            async {
                gate.withPermit {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0) return@withPermit null // estourou o tempo da lista: fica escondido desta vez
                    try {
                        val details = withTimeoutOrNull(minOf(left, TITLE_TIMEOUT_MS)) {
                            withContext(Dispatchers.IO) { source.getMangaUpdate(m, emptyList(), true, false) }.manga
                        } ?: return@withPermit null
                        val adult = AdultRules.isAdult(runCatching { details.title }.getOrNull()?.ifBlank { null } ?: m.title, details.genre)
                        app.db.saveTitleRating(source.id, m.url, adult)
                        m.url to adult
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        failed += m.url
                        null
                    }
                }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    /** Guarda o veredito quando os detalhes do título são carregados (ex.: ao abrir a página dele). */
    suspend fun record(sourceId: Long, url: String, title: String?, genre: String?) {
        if (url.isBlank() || !app.extensions.isMixed(sourceId)) return
        runCatching { app.db.saveTitleRating(sourceId, url, AdultRules.isAdult(title, genre)) }
    }

    companion object {
        const val CONCURRENCY = 4
        const val TITLE_TIMEOUT_MS = 15_000L
        const val TOTAL_TIMEOUT_MS = 30_000L
    }
}
