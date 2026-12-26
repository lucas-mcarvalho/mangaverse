package com.mangaverse.mobile.data

import eu.kanade.tachiyomi.source.model.SManga
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Previsão do próximo capítulo a partir das datas dos que já saíram.
 *
 * As fontes não informam quando sai o próximo capítulo, então a data é estimada pelo ritmo recente:
 * cada número de capítulo conta uma vez (a data mais antiga entre os scans), capítulos antigos reenviados
 * são ignorados e capítulos do mesmo dia viram um só lançamento. O ritmo é o intervalo mais comum entre os
 * últimos lançamentos; um intervalo com o dobro dele (semana de pausa, comum em revistas semanais) ainda
 * conta como regular. Sem ritmo regular, com a obra finalizada ou parada há muito tempo, não há previsão.
 *
 * A mesma regra existe na web (frontend/src/lib/releaseForecast.ts): mudanças aqui devem ir para lá também.
 */
object ReleaseForecast {

    data class Result(
        /** Dia previsto. */
        val date: LocalDate,
        /** Dias entre hoje e a data prevista (negativo se já passou). */
        val daysUntil: Long,
        /** Intervalo típico entre lançamentos, em dias. */
        val intervalDays: Double,
        /** A data prevista já passou e o capítulo ainda não saiu. */
        val late: Boolean,
        /** Quantos lançamentos foram usados na estimativa. */
        val basedOn: Int,
    )

    private const val DAY = 24L * 60 * 60 * 1000
    /** Quantos lançamentos recentes entram na conta (dão 8 intervalos). */
    private const val RECENT = 9
    /** Mínimo de lançamentos com data para haver previsão (3 intervalos). */
    private const val MIN_RELEASES = 4
    /** Fração dos intervalos que precisa bater com o ritmo (ou com o dobro dele, pausa) para contar como regular. */
    private const val MIN_REGULAR = 0.7
    /** Fração dos intervalos que precisa estar perto do próprio ritmo, sem contar pausas. */
    private const val MIN_BASE = 0.4
    /** Tolerância (fração do ritmo) para um intervalo contar como "no ritmo". */
    private const val TOLERANCE = 0.3
    /** Intervalo máximo (dias) para ainda prever algo. */
    private const val MAX_INTERVAL = 60.0

    private val NO_FORECAST_STATUS = setOf(SManga.COMPLETED, SManga.PUBLISHING_FINISHED, SManga.CANCELLED, SManga.ON_HIATUS)

    fun forecast(chapters: List<Chapter>, status: Int, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Result? {
        if (status in NO_FORECAST_STATUS) return null

        // uma data por número de capítulo: a primeira vez que ele apareceu
        val firstSeen = HashMap<String, Long>()
        chapters.forEachIndexed { i, c ->
            val t = c.dateUpload
            if (t <= 0 || t > now + DAY) return@forEachIndexed
            val key = if (c.number >= 0) "n${c.number}" else "i$i"
            val prev = firstSeen[key]
            if (prev == null || t < prev) firstSeen[key] = t
        }

        // só conta o que avançou a obra: um número menor que o maior já lançado é capítulo antigo reenviado
        var highest = Float.NEGATIVE_INFINITY
        val releases = firstSeen.entries.sortedBy { it.value }.filter { (key, _) ->
            val n = if (key.startsWith("n")) key.substring(1).toFloat() else return@filter true
            if (n < highest) return@filter false
            highest = n
            true
        }
        val days = releases.map { Instant.ofEpochMilli(it.value).atZone(zone).toLocalDate().toEpochDay() }
            .distinct().sorted().takeLast(RECENT)
        if (days.size < MIN_RELEASES) return null

        val gaps = days.zipWithNext { a, b -> (b - a).toDouble() }
        val interval = baseInterval(gaps)
        if (interval > MAX_INTERVAL) return null
        fun near(g: Double, target: Double) = abs(g - target) <= interval * TOLERANCE
        val onBase = gaps.count { near(it, interval) }
        val regular = gaps.count { near(it, interval) || near(it, 2 * interval) }
        if (onBase.toDouble() / gaps.size < MIN_BASE || regular.toDouble() / gaps.size < MIN_REGULAR) return null

        val last = days.last()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
        // muito tempo sem nada: provavelmente pausou, e a previsão só confundiria
        if (today - last > maxOf(3 * interval, interval + 14)) return null

        val next = last + maxOf(1L, interval.roundToLong())
        return Result(LocalDate.ofEpochDay(next), next - today, interval, next < today, days.size)
    }

    /** "ritmo semanal", "um a cada ~10 dias"… */
    fun cadenceLabel(intervalDays: Double): String {
        val d = intervalDays.roundToLong()
        return when {
            d <= 1 -> "ritmo diário"
            d == 7L -> "ritmo semanal"
            d == 14L -> "ritmo quinzenal"
            d in 28..31 -> "ritmo mensal"
            else -> "um a cada ~$d dias"
        }
    }

    /**
     * O intervalo mais comum: para cada intervalo, conta quantos ficam a ±25% dele; vence o que reúne mais
     * (no empate, o menor, para uma semana de pausa não virar o ritmo) e o resultado é a mediana do grupo.
     */
    private fun baseInterval(gaps: List<Double>): Double {
        fun around(g: Double) = gaps.filter { it >= g * 0.75 && it <= g * 1.25 }
        var best = around(gaps[0])
        var bestGap = gaps[0]
        for (g in gaps) {
            val group = around(g)
            if (group.size > best.size || (group.size == best.size && g < bestGap)) { best = group; bestGap = g }
        }
        return median(best)
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2
    }
}
