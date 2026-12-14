package com.mangaverse.provider;

import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

import com.mangaverse.provider.spi.ContentProvider;
import com.mangaverse.provider.spi.RemoteTitle;
import com.mangaverse.provider.suwayomi.SuwayomiSourceProvider;
import com.mangaverse.settings.SettingsService;

import jakarta.annotation.PreDestroy;

/**
 * Filtro +18 por título. Com o modo +18 desligado, as fontes só de conteúdo adulto já ficam escondidas; aqui ficam
 * as fontes comuns que misturam alguns títulos adultos ("MIXED", ex.: Nexus Mangás): cada título delas é conferido
 * pelos gêneros antes de aparecer no Explorar. O veredito fica em {@code title_ratings}: cada título só é conferido
 * uma vez. Mesmas regras do app Android (AdultRules).
 */
@Service
public class AdultTitles {

    private static final Logger log = LoggerFactory.getLogger(AdultTitles.class);
    static final int CONCURRENCY = 4;
    static final long TITLE_TIMEOUT_MS = 20_000;
    static final long TOTAL_TIMEOUT_MS = 40_000;

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Set<String> ADULT_GENRES = Set.of(
            "hentai", "adulto", "adulta", "adult", "adults only", "conteudo adulto", "adult content", "+18", "18+", "r18",
            "r-18", "smut", "erotico", "erotica", "erotic", "ero", "porno", "pornografico", "pornografia", "porn", "sexo",
            "sexual", "nsfw", "explicito", "explicit");
    private static final Pattern ADULT_GENRE_PARTS =
            Pattern.compile("hentai|\\+18|18\\+|\\bporn|\\bsmut\\b|\\berot|\\bnsfw\\b|sexo explicito|conteudo adulto");
    private static final Pattern ADULT_TITLE =
            Pattern.compile("\\bhentai\\b|\\bporn|\\bxxx\\b|\\+18|\\b18\\+|\\bnsfw\\b", Pattern.CASE_INSENSITIVE);

    private final ProviderRepository providers;
    private final ProviderRegistry registry;
    private final ProviderService providerService;
    private final SettingsService settings;
    private final JdbcTemplate jdbc;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore gate = new Semaphore(CONCURRENCY);

    public AdultTitles(ProviderRepository providers, ProviderRegistry registry, ProviderService providerService,
                       SettingsService settings, JdbcTemplate jdbc) {
        this.providers = providers;
        this.registry = registry;
        this.providerService = providerService;
        this.settings = settings;
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ regras

    private static String normalize(String s) {
        return DIACRITICS.matcher(Normalizer.normalize(s, Normalizer.Form.NFKD)).replaceAll("").toLowerCase(Locale.ROOT).trim();
    }

    /** Algum gênero indica conteúdo adulto ("Ecchi" e "Mature" não contam: são comuns em títulos que não são adultos). */
    public static boolean adultGenres(Collection<String> genres) {
        if (genres == null) {
            return false;
        }
        for (String raw : genres) {
            if (raw == null) {
                continue;
            }
            for (String part : raw.split("[,;|]")) {
                String g = normalize(part);
                if (!g.isEmpty() && (ADULT_GENRES.contains(g) || ADULT_GENRE_PARTS.matcher(g).find())) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean adultTitle(String title) {
        return title != null && ADULT_TITLE.matcher(title).find();
    }

    public static boolean isAdult(String title, Collection<String> genres) {
        return adultTitle(title) || adultGenres(genres);
    }

    // ------------------------------------------------------------------ filtro

    /**
     * Títulos da fonte que podem aparecer. {@code verify}: conferir pelos detalhes os títulos ainda sem veredito
     * (Explorar); sem ele (pesquisa), vale o que já é conhecido e o nome.
     */
    public List<RemoteTitle> filter(String providerCode, List<RemoteTitle> items, boolean verify) {
        if (items == null || items.isEmpty() || settings.adultMode()) {
            return items;
        }
        List<RemoteTitle> cheap = items.stream().filter(t -> !adultTitle(t.title())).toList();
        boolean mixed = providers.findByCode(providerCode).map(Provider::isMixedContent).orElse(false);
        if (!mixed) {
            return cheap;
        }
        Map<String, Boolean> known = ratings(providerCode, cheap.stream().map(RemoteTitle::externalId).toList());
        List<RemoteTitle> unknown = cheap.stream().filter(t -> !known.containsKey(t.externalId())).toList();
        Map<String, Boolean> checked = new HashMap<>();
        Set<String> failed = ConcurrentHashMap.newKeySet();
        if (verify && !unknown.isEmpty()) {
            checked.putAll(check(providerCode, unknown, failed));
        }
        List<RemoteTitle> out = new ArrayList<>();
        for (RemoteTitle t : cheap) {
            Boolean adult = known.containsKey(t.externalId()) ? known.get(t.externalId()) : checked.get(t.externalId());
            // sem veredito: na pesquisa aparece; no Explorar, só se não deu para conferir por erro da fonte
            boolean show = adult != null ? !adult : !verify || failed.contains(t.externalId());
            if (show) {
                out.add(t);
            }
        }
        if (out.size() < cheap.size()) {
            log.debug("Filtro +18: {} de {} título(s) escondido(s) em {}", cheap.size() - out.size(), cheap.size(), providerCode);
        }
        return out;
    }

    private Map<String, Boolean> check(String providerCode, List<RemoteTitle> titles, Set<String> failed) {
        ContentProvider provider = registry.require(providerCode);
        long deadline = System.currentTimeMillis() + TOTAL_TIMEOUT_MS;
        Map<String, Future<Boolean>> futures = new HashMap<>();
        for (RemoteTitle t : titles) {
            futures.put(t.externalId(), executor.submit(() -> {
                gate.acquire();
                try {
                    if (System.currentTimeMillis() > deadline) {
                        return null;
                    }
                    List<String> genres = provider instanceof SuwayomiSourceProvider s
                            ? s.genres(t.externalId())
                            : providerService.details(providerCode, t.externalId()).genres();
                    boolean adult = isAdult(t.title(), genres);
                    save(providerCode, t.externalId(), adult);
                    return adult;
                } catch (RuntimeException e) {
                    failed.add(t.externalId());
                    log.debug("Filtro +18: não deu para conferir {} em {}: {}", t.externalId(), providerCode, e.getMessage());
                    return null;
                } finally {
                    gate.release();
                }
            }));
        }
        Map<String, Boolean> out = new HashMap<>();
        for (Map.Entry<String, Future<Boolean>> e : futures.entrySet()) {
            try {
                long left = Math.max(1, Math.min(TITLE_TIMEOUT_MS, deadline - System.currentTimeMillis()));
                Boolean adult = e.getValue().get(left, TimeUnit.MILLISECONDS);
                if (adult != null) {
                    out.put(e.getKey(), adult);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ex) {
                e.getValue().cancel(true); // tempo esgotado: fica escondido desta vez
            }
        }
        return out;
    }

    /** Guarda o veredito quando os detalhes do título são abertos (fontes "MIXED"). */
    public void record(String providerCode, String externalId, String title, Collection<String> genres) {
        if (externalId == null || !providers.findByCode(providerCode).map(Provider::isMixedContent).orElse(false)) {
            return;
        }
        try {
            save(providerCode, externalId, isAdult(title, genres));
        } catch (RuntimeException e) {
            log.debug("Filtro +18: não deu para guardar {}: {}", externalId, e.getMessage());
        }
    }

    private Map<String, Boolean> ratings(String providerCode, List<String> ids) {
        Map<String, Boolean> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        jdbc.query("SELECT external_id, adult FROM title_ratings WHERE provider_code = ? AND external_id = ANY (?)",
                ps -> {
                    ps.setString(1, providerCode);
                    ps.setArray(2, ps.getConnection().createArrayOf("varchar", ids.toArray()));
                },
                (RowCallbackHandler) rs -> out.put(rs.getString(1), rs.getBoolean(2)));
        return out;
    }

    private void save(String providerCode, String externalId, boolean adult) {
        jdbc.update("""
                INSERT INTO title_ratings (provider_code, external_id, adult, checked_at) VALUES (?, ?, ?, ?)
                ON CONFLICT (provider_code, external_id) DO UPDATE SET adult = EXCLUDED.adult, checked_at = EXCLUDED.checked_at""",
                providerCode, externalId, adult, Timestamp.from(Instant.now()));
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
