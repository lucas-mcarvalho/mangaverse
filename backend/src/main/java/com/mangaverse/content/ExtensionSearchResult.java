package com.mangaverse.content;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Uma fonte que tem o título pesquisado na busca em todas as extensões, com a nota de qualidade. */
@Entity
@Table(name = "extension_search_results")
public class ExtensionSearchResult {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID searchId;
    private String providerCode;
    private String externalId;
    private String pkgName;
    private String extensionName;
    private String iconUrl;
    private String sourceName;
    private String language;
    private String remoteTitle;
    private String coverUrl;
    private BigDecimal matchScore;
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
    private boolean wasInstalled;
    private Instant evaluatedAt;

    protected ExtensionSearchResult() {
    }

    public ExtensionSearchResult(UUID searchId, String providerCode, String externalId) {
        this.searchId = searchId;
        this.providerCode = providerCode;
        this.externalId = externalId;
    }

    public void applyScore(SourceScore.Result r) {
        score = r.total();
        coverageScore = r.coverage();
        freshnessScore = r.freshness();
        pageTestScore = r.pageTest();
        languageScore = r.language();
        latencyScore = r.latency();
    }

    public SourceScore.Measures measures() {
        return new SourceScore.Measures(chapterCount, lastChapter, lastUpdate, pageTestOk, language, latencyMs);
    }

    /** Copia o que foi medido na fonte (capítulos, teste de leitura e tempo de resposta). */
    public void apply(SourceEvaluator.Measured m) {
        chapterCount = m.chapterCount();
        lastChapter = m.lastChapter();
        lastUpdate = m.lastUpdate();
        pageTestOk = m.pageTestOk();
        pageTestError = cut(m.pageTestError(), 500);
        latencyMs = m.latencyMs();
    }

    public UUID getId() { return id; }
    public UUID getSearchId() { return searchId; }
    public String getProviderCode() { return providerCode; }
    public String getExternalId() { return externalId; }
    public String getPkgName() { return pkgName; }
    public void setPkgName(String pkgName) { this.pkgName = cut(pkgName, 200); }
    public String getExtensionName() { return extensionName; }
    public void setExtensionName(String extensionName) { this.extensionName = cut(extensionName, 200); }
    public String getIconUrl() { return iconUrl; }
    public void setIconUrl(String iconUrl) { this.iconUrl = iconUrl != null && iconUrl.length() > 1000 ? null : iconUrl; }
    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = cut(sourceName, 200); }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = cut(language, 20); }
    public String getRemoteTitle() { return remoteTitle; }
    public void setRemoteTitle(String remoteTitle) { this.remoteTitle = cut(remoteTitle, 500); }
    public String getCoverUrl() { return coverUrl; }
    public void setCoverUrl(String coverUrl) { this.coverUrl = coverUrl != null && coverUrl.length() > 2000 ? null : coverUrl; }
    public double getMatchScore() { return matchScore == null ? 0 : matchScore.doubleValue(); }
    public void setMatchScore(double match) { this.matchScore = BigDecimal.valueOf(Math.max(0, Math.min(1, match))).setScale(3, java.math.RoundingMode.HALF_UP); }
    public int getScore() { return score; }
    public int getCoverageScore() { return coverageScore; }
    public int getFreshnessScore() { return freshnessScore; }
    public int getPageTestScore() { return pageTestScore; }
    public int getLanguageScore() { return languageScore; }
    public int getLatencyScore() { return latencyScore; }
    public int getChapterCount() { return chapterCount; }
    public BigDecimal getLastChapter() { return lastChapter; }
    public Instant getLastUpdate() { return lastUpdate; }
    public boolean isPageTestOk() { return pageTestOk; }
    public String getPageTestError() { return pageTestError; }
    public Integer getLatencyMs() { return latencyMs; }
    public boolean isWasInstalled() { return wasInstalled; }
    public void setWasInstalled(boolean wasInstalled) { this.wasInstalled = wasInstalled; }
    public Instant getEvaluatedAt() { return evaluatedAt; }
    public void setEvaluatedAt(Instant evaluatedAt) { this.evaluatedAt = evaluatedAt; }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
