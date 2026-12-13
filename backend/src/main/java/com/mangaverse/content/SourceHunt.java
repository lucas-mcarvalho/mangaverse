package com.mangaverse.content;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mangaverse.common.StringListConverter;

import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Caçada de fontes de um título: sonda extensões não instaladas e avalia cada fonte que tem a obra.
 * Sem título ({@code contentId} nulo) é uma busca em todas as extensões por um nome ({@code query}).
 */
@Entity
@Table(name = "source_hunts")
public class SourceHunt {

    static final int LOG_LINES = 40;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID contentId;

    /** Texto pesquisado (só na busca em todas as extensões). */
    private String query;

    /** Máximo de extensões não instaladas a testar na busca (0 = todas). */
    private Integer candidateLimit;

    @Enumerated(EnumType.STRING)
    private SourceHuntStatus status = SourceHuntStatus.PENDING;

    private int total;
    private int done;
    private String currentSource;

    @Convert(converter = StringListConverter.class)
    private List<String> preinstalledPackages = new ArrayList<>();

    @Convert(converter = StringListConverter.class)
    private List<String> tempPackages = new ArrayList<>();

    @Convert(converter = StringListConverter.class)
    private List<String> keptPackages = new ArrayList<>();

    @Convert(converter = StringListConverter.class)
    private List<String> log = new ArrayList<>();

    private String error;
    private Instant createdAt;
    private Instant startedAt;
    private Instant finishedAt;

    protected SourceHunt() {
    }

    public SourceHunt(UUID contentId) {
        this.contentId = contentId;
    }

    /** Busca em todas as extensões por um nome, sem título da biblioteca. */
    public static SourceHunt forQuery(String query, int candidateLimit) {
        SourceHunt h = new SourceHunt(null);
        h.query = query;
        h.candidateLimit = candidateLimit;
        return h;
    }

    @PrePersist
    void prePersist() {
        createdAt = Instant.now();
    }

    /** Acrescenta uma linha ao log curto (só as últimas {@value #LOG_LINES} ficam guardadas). */
    public void addLog(String line) {
        List<String> next = new ArrayList<>(log);
        next.add(line.replace('\n', ' '));
        log = next.size() > LOG_LINES ? new ArrayList<>(next.subList(next.size() - LOG_LINES, next.size())) : next;
    }

    public void addTemp(String pkg) {
        tempPackages = with(tempPackages, pkg);
    }

    public void removeTemp(String pkg) {
        tempPackages = tempPackages.stream().filter(p -> !p.equals(pkg)).toList();
    }

    /** Extensão aprovada: deixa de ser temporária e fica instalada. */
    public void keep(String pkg) {
        removeTemp(pkg);
        keptPackages = with(keptPackages, pkg);
    }

    private static List<String> with(List<String> list, String value) {
        List<String> out = new ArrayList<>(list);
        if (!out.contains(value)) {
            out.add(value);
        }
        return out;
    }

    public UUID getId() { return id; }
    public UUID getContentId() { return contentId; }
    public String getQuery() { return query; }
    public int getCandidateLimit() { return candidateLimit == null ? 0 : candidateLimit; }
    public SourceHuntStatus getStatus() { return status; }
    public void setStatus(SourceHuntStatus status) { this.status = status; }
    public int getTotal() { return total; }
    public void setTotal(int total) { this.total = total; }
    public int getDone() { return done; }
    public void setDone(int done) { this.done = done; }
    public String getCurrentSource() { return currentSource; }
    public void setCurrentSource(String currentSource) { this.currentSource = currentSource; }
    public List<String> getPreinstalledPackages() { return preinstalledPackages; }
    public void setPreinstalledPackages(List<String> packages) { this.preinstalledPackages = new ArrayList<>(packages); }
    public List<String> getTempPackages() { return tempPackages; }
    public List<String> getKeptPackages() { return keptPackages; }
    public List<String> getLog() { return log; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error == null || error.length() <= 1000 ? error : error.substring(0, 1000); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
}
