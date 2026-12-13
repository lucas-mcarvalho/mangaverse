package com.mangaverse.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class SourceScoreTest {

    static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
    static final List<String> LANGS = List.of("pt-br", "en");

    static SourceScore.Context ctx(String maxChapter, int maxCount) {
        return new SourceScore.Context(maxChapter == null ? null : new BigDecimal(maxChapter), maxCount, false, LANGS, NOW);
    }

    static SourceScore.Measures m(int count, String last, Duration age, boolean ok, String lang, Integer latency) {
        return new SourceScore.Measures(count, last == null ? null : new BigDecimal(last), age == null ? null : NOW.minus(age), ok, lang, latency);
    }

    @Test
    void completeFreshPtBrFastSourceScoresHundred() {
        SourceScore.Result r = SourceScore.score(m(120, "120", Duration.ofDays(2), true, "pt-BR", 800), ctx("120", 120));
        assertThat(r).isEqualTo(new SourceScore.Result(100, 40, 20, 15, 15, 10));
    }

    @Test
    void failedReadTestCapsTheScoreAtTwenty() {
        SourceScore.Result r = SourceScore.score(m(120, "120", Duration.ofDays(2), false, "pt-br", 800), ctx("120", 120));
        assertThat(r.pageTest()).isZero();
        assertThat(r.coverage()).isEqualTo(40); // componentes continuam guardados
        assertThat(r.total()).isEqualTo(SourceScore.FAILED_READ_CAP);
    }

    @Test
    void coverageComparesLastChapterAndCountWithTheBestKnown() {
        // metade dos capítulos e último cap. 60 de 120
        assertThat(SourceScore.coverage(m(60, "60", null, true, null, null), ctx("120", 120))).isEqualTo(20);
        assertThat(SourceScore.coverage(m(0, null, null, true, null, null), ctx("120", 120))).isZero();
        // sem referência: a própria fonte é a referência
        assertThat(SourceScore.coverage(m(10, "10", null, true, null, null), ctx(null, 0))).isEqualTo(40);
    }

    @Test
    void staleSourcesLosePointsUnlessTheWorkIsCompleted() {
        SourceScore.Context ongoing = ctx("100", 100);
        assertThat(SourceScore.freshness(m(100, "100", Duration.ofDays(3), true, null, null), ongoing)).isEqualTo(20);
        assertThat(SourceScore.freshness(m(100, "100", Duration.ofDays(60), true, null, null), ongoing)).isEqualTo(10);
        assertThat(SourceScore.freshness(m(100, "100", Duration.ofDays(400), true, null, null), ongoing)).isZero();
        assertThat(SourceScore.freshness(m(100, "100", null, true, null, null), ongoing)).isEqualTo(5);

        SourceScore.Context completed = new SourceScore.Context(new BigDecimal("100"), 100, true, LANGS, NOW);
        assertThat(SourceScore.freshness(m(100, "100", Duration.ofDays(400), true, null, null), completed)).isEqualTo(20);
        assertThat(SourceScore.freshness(m(90, "90", Duration.ofDays(400), true, null, null), completed)).isZero();
    }

    @Test
    void languageBonusFollowsTheUserOrder() {
        assertThat(SourceScore.language("pt-BR", LANGS)).isEqualTo(15);
        assertThat(SourceScore.language("pt_br", LANGS)).isEqualTo(15);
        assertThat(SourceScore.language("en", LANGS)).isEqualTo(8);
        assertThat(SourceScore.language("es", LANGS)).isZero();
        assertThat(SourceScore.language(null, LANGS)).isZero();
        assertThat(SourceScore.language("es", List.of("pt-br", "en", "es"))).isEqualTo(4);
    }

    @Test
    void latencyBands() {
        assertThat(SourceScore.latency(1500)).isEqualTo(10);
        assertThat(SourceScore.latency(2500)).isEqualTo(7);
        assertThat(SourceScore.latency(5000)).isEqualTo(4);
        assertThat(SourceScore.latency(10000)).isEqualTo(2);
        assertThat(SourceScore.latency(30000)).isZero();
        assertThat(SourceScore.latency(null)).isZero();
    }
}
