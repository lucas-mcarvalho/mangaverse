package com.mangaverse.content;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Nota de 0 a 100 de uma fonte para um título. Componentes:
 * <ul>
 *   <li>cobertura (até 40): último capítulo vs. o maior conhecido (25) e nº de capítulos legíveis vs. a fonte mais completa (15);</li>
 *   <li>atualização (até 20): dias desde o capítulo mais recente; obra concluída com o último capítulo não perde pontos;</li>
 *   <li>teste de leitura (15): a 1ª página do último capítulo foi baixada de fato;</li>
 *   <li>idioma (até 15): conforme a ordem dos idiomas do usuário;</li>
 *   <li>tempo de resposta (até 10).</li>
 * </ul>
 * Se o teste de leitura falhar, a nota fica limitada a {@value #FAILED_READ_CAP}: a fonte não serve para ler.
 * O mesmo cálculo existe no app Android (SourceScore.kt); mantenha os dois iguais.
 */
public final class SourceScore {

    public static final int FAILED_READ_CAP = 20;

    private SourceScore() {
    }

    /** Dados medidos numa fonte. */
    public record Measures(int readableCount, BigDecimal lastChapter, Instant lastUpdate, boolean pageTestOk,
                           String language, Integer latencyMs) {
    }

    /** Referências da obra: o maior capítulo e a maior contagem vistos entre todas as fontes. */
    public record Context(BigDecimal maxKnownChapter, int maxKnownCount, boolean completed, List<String> languages, Instant now) {
    }

    public record Result(int total, int coverage, int freshness, int pageTest, int language, int latency) {
    }

    public static Result score(Measures m, Context ctx) {
        int coverage = coverage(m, ctx);
        int freshness = freshness(m, ctx);
        int pageTest = m.pageTestOk() ? 15 : 0;
        int language = language(m.language(), ctx.languages());
        int latency = latency(m.latencyMs());
        int total = coverage + freshness + pageTest + language + latency;
        if (!m.pageTestOk()) {
            total = Math.min(total, FAILED_READ_CAP);
        }
        return new Result(Math.max(0, Math.min(100, total)), coverage, freshness, pageTest, language, latency);
    }

    static int coverage(Measures m, Context ctx) {
        if (m.readableCount() <= 0) {
            return 0;
        }
        double lastRatio;
        if (ctx.maxKnownChapter() == null || ctx.maxKnownChapter().signum() <= 0) {
            lastRatio = 1;
        } else if (m.lastChapter() == null) {
            lastRatio = 0;
        } else {
            lastRatio = m.lastChapter().divide(ctx.maxKnownChapter(), 4, RoundingMode.HALF_UP).doubleValue();
        }
        double countRatio = ctx.maxKnownCount() <= 0 ? 1 : (double) m.readableCount() / ctx.maxKnownCount();
        return (int) Math.round(25 * clamp(lastRatio) + 15 * clamp(countRatio));
    }

    static int freshness(Measures m, Context ctx) {
        boolean hasLast = m.lastChapter() != null && ctx.maxKnownChapter() != null
                && m.lastChapter().compareTo(ctx.maxKnownChapter()) >= 0;
        if (ctx.completed() && hasLast) {
            return 20; // obra concluída: ficar "parada" é normal
        }
        if (m.lastUpdate() == null) {
            return m.readableCount() > 0 ? 5 : 0; // fonte não informa datas
        }
        long days = Math.max(0, Duration.between(m.lastUpdate(), ctx.now()).toDays());
        if (days <= 14) {
            return 20;
        }
        if (days <= 30) {
            return 16;
        }
        if (days <= 90) {
            return 10;
        }
        if (days <= 180) {
            return 5;
        }
        return days <= 365 ? 2 : 0;
    }

    static int language(String language, List<String> userLanguages) {
        if (language == null || userLanguages == null || userLanguages.isEmpty()) {
            return 0;
        }
        String lang = normalize(language);
        for (int i = 0; i < userLanguages.size(); i++) {
            if (normalize(userLanguages.get(i)).equals(lang)) {
                return i == 0 ? 15 : i == 1 ? 8 : 4;
            }
        }
        return 0;
    }

    static int latency(Integer ms) {
        if (ms == null) {
            return 0;
        }
        if (ms <= 1500) {
            return 10;
        }
        if (ms <= 3000) {
            return 7;
        }
        if (ms <= 6000) {
            return 4;
        }
        return ms <= 12000 ? 2 : 0;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static String normalize(String lang) {
        return lang.toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
