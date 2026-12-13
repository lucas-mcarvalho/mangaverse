package com.mangaverse.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Caçador de fontes.
 *
 * @param maxCandidates extensões não instaladas sondadas por caçada
 * @param sourceTimeout tempo máximo para instalar, pesquisar e avaliar uma fonte
 * @param concurrency   fontes sondadas ao mesmo tempo (1–2, para não sobrecarregar o Suwayomi)
 * @param minScore      nota mínima para manter instalada uma extensão sondada
 */
@ConfigurationProperties(prefix = "mangaverse.source-hunt")
public record SourceHuntProperties(@DefaultValue("30") int maxCandidates, @DefaultValue("45s") Duration sourceTimeout,
                                   @DefaultValue("1") int concurrency, @DefaultValue("40") int minScore) {

    public SourceHuntProperties {
        maxCandidates = Math.max(1, Math.min(200, maxCandidates));
        concurrency = Math.max(1, Math.min(2, concurrency));
        sourceTimeout = sourceTimeout == null || sourceTimeout.isNegative() || sourceTimeout.isZero() ? Duration.ofSeconds(45) : sourceTimeout;
        minScore = Math.max(0, Math.min(100, minScore));
    }
}
