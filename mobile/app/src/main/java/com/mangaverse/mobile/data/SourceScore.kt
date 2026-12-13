package com.mangaverse.mobile.data

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Nota de 0 a 100 de uma fonte para um título. Mesmo cálculo do servidor (SourceScore.java): mantenha os dois iguais.
 *
 * - cobertura (até 40): último capítulo vs. o maior conhecido (25) e nº de capítulos vs. a fonte mais completa (15);
 * - atualização (até 20): dias desde o capítulo mais recente; obra concluída com o último capítulo não perde pontos;
 * - teste de leitura (15): a 1ª página do último capítulo foi baixada de fato;
 * - idioma (até 15): conforme a ordem dos idiomas do usuário;
 * - tempo de resposta (até 10).
 *
 * Se o teste de leitura falhar, a nota fica limitada a [FAILED_READ_CAP].
 */
object SourceScore {
    const val FAILED_READ_CAP = 20
    private const val DAY = 24L * 60 * 60 * 1000

    data class Measures(
        val readableCount: Int, val lastChapter: Float?, val lastUpdate: Long?, val pageTestOk: Boolean,
        val language: String?, val latencyMs: Int?,
    )

    data class Context(val maxKnownChapter: Float?, val maxKnownCount: Int, val completed: Boolean, val languages: List<String>, val now: Long)

    data class Result(val total: Int, val coverage: Int, val freshness: Int, val pageTest: Int, val language: Int, val latency: Int)

    fun score(m: Measures, ctx: Context): Result {
        val coverage = coverage(m, ctx)
        val freshness = freshness(m, ctx)
        val pageTest = if (m.pageTestOk) 15 else 0
        val language = language(m.language, ctx.languages)
        val latency = latency(m.latencyMs)
        var total = coverage + freshness + pageTest + language + latency
        if (!m.pageTestOk) total = min(total, FAILED_READ_CAP)
        return Result(total.coerceIn(0, 100), coverage, freshness, pageTest, language, latency)
    }

    fun coverage(m: Measures, ctx: Context): Int {
        if (m.readableCount <= 0) return 0
        val maxChapter = ctx.maxKnownChapter
        val lastRatio = when {
            maxChapter == null || maxChapter <= 0f -> 1.0
            m.lastChapter == null -> 0.0
            else -> m.lastChapter.toDouble() / maxChapter
        }
        val countRatio = if (ctx.maxKnownCount <= 0) 1.0 else m.readableCount.toDouble() / ctx.maxKnownCount
        return (25 * lastRatio.coerceIn(0.0, 1.0) + 15 * countRatio.coerceIn(0.0, 1.0)).roundToInt()
    }

    fun freshness(m: Measures, ctx: Context): Int {
        val hasLast = m.lastChapter != null && ctx.maxKnownChapter != null && m.lastChapter >= ctx.maxKnownChapter
        if (ctx.completed && hasLast) return 20 // obra concluída: ficar "parada" é normal
        val updated = m.lastUpdate ?: return if (m.readableCount > 0) 5 else 0 // fonte não informa datas
        val days = max(0L, (ctx.now - updated) / DAY)
        return when {
            days <= 14 -> 20
            days <= 30 -> 16
            days <= 90 -> 10
            days <= 180 -> 5
            days <= 365 -> 2
            else -> 0
        }
    }

    fun language(language: String?, userLanguages: List<String>): Int {
        if (language == null) return 0
        val i = userLanguages.map { normalizeLang(it) }.indexOf(normalizeLang(language))
        return when (i) {
            -1 -> 0
            0 -> 15
            1 -> 8
            else -> 4
        }
    }

    fun latency(ms: Int?): Int = when {
        ms == null -> 0
        ms <= 1500 -> 10
        ms <= 3000 -> 7
        ms <= 6000 -> 4
        ms <= 12000 -> 2
        else -> 0
    }

    fun normalizeLang(lang: String): String = lang.lowercase(Locale.ROOT).replace('_', '-')

    private val DIACRITICS = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    /** Nome normalizado para saber se é a mesma obra (igual ao TextNormalizer do servidor). */
    fun normalizeTitle(title: String?): String {
        if (title == null) return ""
        var n = Normalizer.normalize(title, Normalizer.Form.NFKD).replace(DIACRITICS, "")
        n = n.lowercase(Locale.ROOT).replace("&", " and ").replace(NON_ALNUM, " ").trim()
        if (n.startsWith("the ")) n = n.substring(4)
        return n.replace(Regex("\\s+"), " ")
    }

    /**
     * Semelhança (0 a 1) entre o nome pesquisado e um título encontrado, a mesma do servidor: 1 = igual, 0,9 = começa
     * com o nome, senão a fração das palavras pesquisadas presentes (com um peso pequeno para o tamanho).
     */
    fun similarity(query: String?, title: String?): Double {
        val q = normalizeTitle(query)
        val t = normalizeTitle(title)
        if (q.isEmpty() || t.isEmpty()) return 0.0
        if (q == t) return 1.0
        if (t.startsWith(q)) return 0.9
        val tokens = q.split(" ")
        val hits = tokens.count { " $t ".contains(" $it ") }
        return 0.75 * hits / tokens.size + 0.15 * minOf(1.0, q.length.toDouble() / t.length)
    }

    /** Motivo legível de uma falha de leitura (Cloudflare, tempo esgotado, 404...). */
    fun reason(e: Throwable): String {
        val root = generateSequence(e) { it.cause }.last()
        if (e is kotlinx.coroutines.TimeoutCancellationException || root is java.net.SocketTimeoutException) return "Tempo esgotado"
        val raw = e.message ?: root.message ?: root.javaClass.simpleName
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            "cloudflare" in lower || "captcha" in lower -> "Bloqueada pelo Cloudflare"
            "timeout" in lower || "timed out" in lower -> "Tempo esgotado"
            "http error 404" in lower || "not found" in lower -> "Não encontrada (404)"
            "http error 403" in lower || "forbidden" in lower -> "Acesso negado (403)"
            root is java.net.UnknownHostException -> "Sem conexão ou site fora do ar"
            else -> raw.take(200)
        }
    }
}
