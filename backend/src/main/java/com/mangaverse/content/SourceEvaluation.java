package com.mangaverse.content;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Nota de qualidade de uma fonte para um título, com os componentes guardados separados. */
@Entity
@Table(name = "source_evaluations")
public class SourceEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID contentId;
    private String providerCode;
    private String pkgName;
    private String sourceName;
    private String language;
    private String externalId;
    private String remoteTitle;
    private int score;
    private int coverageScore;
    private int freshnessScore;
    private int pageTestScore;
    private int languageScore;
    private int latencyScore;
    private int chapterCount;
    private BigDecimal lastChapter;
    private Instant lastUpdate;
    private boolean pageTestOk;
    private String pageTestError;
    private Integer latencyMs;
    private boolean installedByHunt;
    private Instant evaluatedAt;

    protected SourceEvaluation() {
    }

    public SourceEvaluation(UUID contentId, String providerCode, String externalId) {
        this.contentId = contentId;
        this.providerCode = providerCode;
        this.externalId = externalId;
    }

    /** Grava a nota calculada (os componentes ficam separados para exibir e recalcular). */
    public void applyScore(SourceScore.Result r) {
        score = r.total();
        coverageScore = r.coverage();
        freshnessScore = r.freshness();
        pageTestScore = r.pageTest();
        languageScore = r.language();
        latencyScore = r.latency();
    }

    /** Dados medidos, na forma usada pelo cálculo da nota. */
    public SourceScore.Measures measures() {
        return new SourceScore.Measures(chapterCount, lastChapter, lastUpdate, pageTestOk, language, latencyMs);
    }

    public UUID getId() { return id; }
    public UUID getContentId() { return contentId; }
    public String getProviderCode() { return providerCode; }
    public String getPkgName() { return pkgName; }
    public void setPkgName(String pkgName) { this.pkgName = pkgName; }
    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = cut(sourceName, 200); }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = cut(language, 20); }
    public String getExternalId() { return externalId; }
    public String getRemoteTitle() { return remoteTitle; }
    public void setRemoteTitle(String remoteTitle) { this.remoteTitle = cut(remoteTitle, 500); }
    public int getScore() { return score; }
    public int getCoverageScore() { return coverageScore; }
    public int getFreshnessScore() { return freshnessScore; }
    public int getPageTestScore() { return pageTestScore; }
    public int getLanguageScore() { return languageScore; }
    public int getLatencyScore() { return latencyScore; }
    public int getChapterCount() { return chapterCount; }
    public void setChapterCount(int chapterCount) { this.chapterCount = chapterCount; }
    public BigDecimal getLastChapter() { return lastChapter; }
    public void setLastChapter(BigDecimal lastChapter) { this.lastChapter = lastChapter; }
    public Instant getLastUpdate() { return lastUpdate; }
    public void setLastUpdate(Instant lastUpdate) { this.lastUpdate = lastUpdate; }
    public boolean isPageTestOk() { return pageTestOk; }
    public void setPageTestOk(boolean pageTestOk) { this.pageTestOk = pageTestOk; }
    public String getPageTestError() { return pageTestError; }
    public void setPageTestError(String pageTestError) { this.pageTestError = cut(pageTestError, 500); }
    public Integer getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }
    public boolean isInstalledByHunt() { return installedByHunt; }
    public void setInstalledByHunt(boolean installedByHunt) { this.installedByHunt = installedByHunt; }
    public Instant getEvaluatedAt() { return evaluatedAt; }
    public void setEvaluatedAt(Instant evaluatedAt) { this.evaluatedAt = evaluatedAt; }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
