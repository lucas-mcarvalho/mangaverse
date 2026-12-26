package com.mangaverse.mobile.data

import eu.kanade.tachiyomi.source.model.SManga
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReleaseForecastTest {

    private val zone = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 12, 20)
    private val now = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
    private val day = 24L * 60 * 60 * 1000

    /** Um capítulo por item, numerados em ordem, publicados há [daysAgo] dias. */
    private fun chapters(vararg daysAgo: Int, firstNumber: Int = 1) = daysAgo.mapIndexed { i, d ->
        Chapter(i.toLong(), 1, "/c$i", "Cap. ${i + firstNumber}", null, (i + firstNumber).toFloat(), now - d * day, i, false, 0, 0, 0)
    }

    private fun forecast(list: List<Chapter>, status: Int = SManga.ONGOING) = ReleaseForecast.forecast(list, status, now, zone)

    @Test
    fun weeklySeriesPredictsOneWeekAfterTheLastChapter() {
        val f = forecast(chapters(52, 45, 38, 31, 24, 17, 10, 3))!!
        assertEquals(today.plusDays(4), f.date)
        assertEquals(4L, f.daysUntil)
        assertFalse(f.late)
        assertEquals("ritmo semanal", ReleaseForecast.cadenceLabel(f.intervalDays))
    }

    @Test
    fun laterScansOfTheSameChapterDoNotCount() {
        val first = chapters(52, 45, 38, 31, 24, 17, 10, 3)
        val later = first.map { it.copy(id = it.id + 100, dateUpload = it.dateUpload + 3 * day) }
        assertEquals(today.plusDays(4), forecast(first + later)!!.date)
    }

    @Test
    fun overdueChapterIsMarkedLate() {
        val f = forecast(chapters(59, 52, 45, 38, 31, 24, 17, 10))!!
        assertTrue(f.late)
        assertEquals(-3L, f.daysUntil)
    }

    @Test
    fun noForecastWhenTheSeriesStoppedOrEnded() {
        assertNull(forecast(chapters(79, 72, 65, 58, 51, 44, 37, 30)))
        assertNull(forecast(chapters(52, 45, 38, 31, 24, 17, 10, 3), SManga.COMPLETED))
        assertNull(forecast(chapters(52, 45, 38, 31, 24, 17, 10, 3), SManga.ON_HIATUS))
    }

    @Test
    fun noForecastWithoutARegularRhythmOrEnoughDates() {
        assertNull(forecast(chapters(90, 60, 58, 40, 39, 10, 9, 2)))
        assertNull(forecast(chapters(14, 7, 0)))
        assertNull(forecast(chapters(14, 7, 0).map { it.copy(dateUpload = 0) }))
    }

    @Test
    fun oneSkippedWeekKeepsTheWeeklyRhythm() {
        assertEquals(today.plusDays(4), forecast(chapters(59, 52, 45, 31, 24, 17, 10, 3))!!.date)
    }

    @Test
    fun backlogUploadedOnTheSameDayCountsAsOneRelease() {
        val list = chapters(300, 300, 300, 300) + chapters(24, 17, 10, 3, firstNumber = 11)
        assertEquals(today.plusDays(4), forecast(list)!!.date)
    }

    @Test
    fun reuploadedOldChapterIsIgnored() {
        // capítulos 11..18 semanais; o capítulo 3, que faltava, é enviado numa data fora do ritmo
        val weekly = chapters(52, 45, 38, 31, 24, 17, 10, 3, firstNumber = 11)
        val list = weekly + chapters(21, firstNumber = 3).map { it.copy(id = 99, url = "/old") }
        assertEquals(forecast(weekly)!!, forecast(list))
    }

    @Test
    fun weeklyWithBreakWeeksStaysWeekly() {
        // datas reais de One Piece em pt-br (set.–dez./2026): semanal, com semanas de pausa
        val f = forecast(chapters(86, 73, 66, 52, 44, 31, 24, 17, 3))!!
        assertEquals(today.plusDays(4), f.date)
        assertEquals("ritmo semanal", ReleaseForecast.cadenceLabel(f.intervalDays))
    }

    @Test
    fun scansWithVeryUnevenGapsHaveNoForecast() {
        // datas reais de Blue Lock em pt-br: intervalos de 4, 11, 5, 14, 7, 6 e 17 dias
        assertNull(forecast(chapters(73, 69, 58, 53, 39, 32, 26, 9)))
    }

    @Test
    fun dailySeriesPredictsTomorrow() {
        val f = forecast(chapters(6, 5, 4, 3, 2, 1, 0))!!
        assertEquals(1L, f.daysUntil)
        assertEquals("ritmo diário", ReleaseForecast.cadenceLabel(f.intervalDays))
    }

    @Test
    fun cadenceLabels() {
        assertEquals("ritmo quinzenal", ReleaseForecast.cadenceLabel(14.0))
        assertEquals("ritmo mensal", ReleaseForecast.cadenceLabel(30.0))
        assertEquals("um a cada ~10 dias", ReleaseForecast.cadenceLabel(10.0))
    }
}
