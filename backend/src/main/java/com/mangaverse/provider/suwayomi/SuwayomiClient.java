package com.mangaverse.provider.suwayomi;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.function.client.WebClient;

import com.mangaverse.common.Json;
import com.mangaverse.common.RateLimiter;
import com.mangaverse.config.AppProperties;
import com.mangaverse.config.HttpSupport;
import com.mangaverse.provider.spi.FetchedImage;
import com.mangaverse.provider.spi.ProviderException;
import com.mangaverse.storage.archive.ImageTypes;

import tools.jackson.databind.JsonNode;

/**
 * Cliente da API GraphQL do Suwayomi Server.
 * As operações abaixo foram conferidas por introspecção do schema da versão v2.4.2366
 * (ver docs/suwayomi-schema.md). Execução de extensões fica inteiramente a cargo do Suwayomi.
 */
public class SuwayomiClient {

    public static final String CODE = "suwayomi";
    // O Byparr do Suwayomi pode levar até 150 s para passar pelo Cloudflare.
    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(165);
    /**
     * A extensão da fonte desiste do desafio do Cloudflare em 20–30 s, mas o Byparr continua e guarda o
     * cookie: novas tentativas durante este prazo costumam passar assim que ele termina. O prazo cabe
     * no limite de 180 s do navegador e permite uma nova tentativa depois de um desafio de 2 min.
     */
    static final Duration CLOUDFLARE_RETRY_BUDGET = Duration.ofSeconds(160);
    private static final Logger log = LoggerFactory.getLogger(SuwayomiClient.class);

    public static final String Q_ABOUT = "query { aboutServer { name version buildType } }";

    public static final String Q_SOURCES = """
            query { sources { nodes { id name lang displayName iconUrl isConfigurable supportsLatest contentWarning
              extension { pkgName name } } } }""";

    public static final String Q_EXTENSIONS = """
            query { extensions { nodes { pkgName name lang versionName iconUrl isInstalled hasUpdate isObsolete
              contentWarning storeIndexUrl } } }""";

    public static final String Q_STORES = "query { extensionStores { nodes { name indexUrl badgeLabel isLegacy } } }";

    public static final String M_FETCH_EXTENSIONS = "mutation { fetchExtensions(input: {}) { extensions { pkgName } } }";

    public static final String M_UPDATE_EXTENSION = """
            mutation($id: String!, $patch: UpdateExtensionPatchInput!) {
              updateExtension(input: {id: $id, patch: $patch}) { extension { pkgName isInstalled hasUpdate } } }""";

    public static final String M_ADD_STORE = """
            mutation($url: String!) { addExtensionStore(input: {indexUrl: $url}) { extensionStore { name indexUrl } } }""";

    public static final String M_REMOVE_STORE = """
            mutation($url: String!) { removeExtensionStore(input: {indexUrl: $url}) { extensionStore { indexUrl } } }""";

    public static final String MANGA_FIELDS = "id title thumbnailUrl url realUrl status description author artist genre sourceId";

    public static final String M_SEARCH = """
            mutation($source: LongString!, $query: String, $page: Int!, $type: FetchSourceMangaType!) {
              fetchSourceManga(input: {source: $source, type: $type, query: $query, page: $page}) {
                hasNextPage mangas { %s } } }""".formatted(MANGA_FIELDS);

    public static final String M_SEARCH_FILTERED = """
            mutation($source: LongString!, $page: Int!, $filters: [FilterChangeInput!]) {
              fetchSourceManga(input: {source: $source, type: SEARCH, query: "", page: $page, filters: $filters}) {
                hasNextPage mangas { %s } } }""".formatted(MANGA_FIELDS);

    /** Filtros da busca de uma fonte (usados para achar os gêneros). Conferido no schema v2.4.2366. */
    public static final String Q_SOURCE_FILTERS = """
            query($id: LongString!) { source(id: $id) { filters { __typename
              ... on CheckBoxFilter { name } ... on TriStateFilter { name } ... on SelectFilter { name values }
              ... on TextFilter { name } ... on HeaderFilter { name } ... on SortFilter { name }
              ... on GroupFilter { name filters { __typename ... on CheckBoxFilter { name } ... on TriStateFilter { name } } } } } }""";

    public static final String M_FETCH_MANGA_AND_CHAPTERS = """
            mutation($id: Int!) { fetchMangaAndChapters(input: {id: $id, fetchManga: true, fetchChapters: true}) {
              manga { %s source { id name lang } }
              chapters { id name chapterNumber scanlator uploadDate pageCount sourceOrder realUrl } } }""".formatted(MANGA_FIELDS);

    public static final String Q_MANGA = "query($id: Int!) { manga(id: $id) { %s source { id name lang } } }".formatted(MANGA_FIELDS);

    /** Só os detalhes (sem capítulos): usado pelo filtro +18 por título. */
    public static final String M_FETCH_MANGA_GENRES = "mutation($id: Int!) { fetchManga(input: {id: $id}) { manga { id title genre } } }";
    public static final String M_FETCH_MANGA = "mutation($id: Int!) { fetchManga(input: {id: $id}) { manga { id thumbnailUrl } } }";

    public static final String M_FETCH_PAGES = "mutation($id: Int!) { fetchChapterPages(input: {chapterId: $id}) { pages } }";

    private final AppProperties.Suwayomi config;
    private final HttpSupport http;
    private final WebClient client;
    private final RateLimiter limiter;
    Duration cloudflareRetryDelay = Duration.ofSeconds(10);
    /** Filtros por fonte: algumas extensões só preenchem os gêneros depois da primeira listagem, então dura pouco. */
    private final com.github.benmanes.caffeine.cache.Cache<String, JsonNode> filterCache =
            com.github.benmanes.caffeine.cache.Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(10)).maximumSize(200).build();

    public SuwayomiClient(AppProperties.Suwayomi config, HttpSupport http) {
        this(config, http, http.client(config.baseUrl(), REQUEST_TIMEOUT));
    }

    SuwayomiClient(AppProperties.Suwayomi config, HttpSupport http, WebClient client) {
        this.config = config;
        this.http = http;
        this.client = client;
        this.limiter = new RateLimiter(config.requestsPerSecond());
    }

    public boolean enabled() {
        return config.enabled();
    }

    public String baseUrl() {
        return config.baseUrl();
    }

    public String defaultExtensionStore() {
        return config.defaultExtensionStore();
    }

    public int maxSourcesPerSearch() {
        return config.maxSourcesPerSearch();
    }

    /** Executa uma operação GraphQL. Respostas parciais são aceitas quando {@code allowPartial} é verdadeiro. */
    public JsonNode execute(String query, Map<String, Object> variables, boolean allowPartial) {
        long deadline = System.nanoTime() + CLOUDFLARE_RETRY_BUDGET.toNanos();
        for (int attempt = 1; ; attempt++) {
            try {
                return executeOnce(query, variables, allowPartial);
            } catch (CloudflareChallenge e) {
                if (System.nanoTime() + cloudflareRetryDelay.toNanos() >= deadline) {
                    throw e;
                }
                log.info("Cloudflare ainda em resolução pelo Byparr; nova tentativa {} em {} s", attempt + 1,
                        cloudflareRetryDelay.toSeconds());
                try {
                    Thread.sleep(cloudflareRetryDelay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /** Desafio do Cloudflare que falhou com a integração ativa; vale tentar de novo. */
    private static final class CloudflareChallenge extends ProviderException {
        CloudflareChallenge(String message) {
            super(CODE, message);
        }
    }

    private JsonNode executeOnce(String query, Map<String, Object> variables, boolean allowPartial) {
        if (!config.enabled()) {
            throw new ProviderException(CODE, "Integração com Suwayomi desabilitada.");
        }
        limiter.acquire();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("query", query);
        payload.put("variables", variables == null ? Map.of() : variables);
        JsonNode body = http.execute(CODE, client.post().uri("/api/graphql")
                .headers(this::authorize)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload)
                .retrieve()
                .bodyToMono(JsonNode.class), 1, REQUEST_TIMEOUT);
        if (body == null) {
            throw new ProviderException(CODE, "Resposta vazia do Suwayomi.");
        }
        JsonNode errors = body.path("errors");
        JsonNode data = body.path("data");
        if (errors.isArray() && !errors.isEmpty()) {
            List<String> messages = new ArrayList<>();
            boolean challenge = false;
            for (JsonNode e : errors) {
                String raw = Json.text(e, "message");
                String lower = raw == null ? "" : raw.toLowerCase(java.util.Locale.ROOT);
                challenge |= lower.contains("cloudflare") && !lower.contains("bypass currently disabled");
                messages.add(friendlyError(raw));
            }
            if (!allowPartial || data.isMissingNode() || data.isNull()) {
                String message = "Erro do Suwayomi: " + String.join("; ", messages);
                throw challenge ? new CloudflareChallenge(message) : new ProviderException(CODE, message);
            }
        }
        return data;
    }

    public JsonNode execute(String query, Map<String, Object> variables) {
        return execute(query, variables, false);
    }

    /**
     * Resume erros do Suwayomi para exibição: remove stack traces e o prefixo técnico do GraphQL
     * e diferencia a integração Cloudflare desativada de uma tentativa que falhou.
     */
    static String friendlyError(String raw) {
        if (raw == null || raw.isBlank()) {
            return "erro desconhecido";
        }
        String lower = raw.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("cloudflare bypass currently disabled")) {
            return "A fonte usa Cloudflare e a integração está desativada no Suwayomi. Ative FLARESOLVERR_ENABLED e configure o serviço Byparr/FlareSolverr.";
        }
        if (lower.contains("cloudflare")) {
            return "O Cloudflare bloqueou o acesso à fonte. Verifique o serviço Byparr/FlareSolverr e os logs do Suwayomi; a tentativa pode falhar mesmo com a integração ativa.";
        }
        String first = raw.lines().findFirst().orElse(raw).trim();
        first = first.replaceFirst("^Exception while fetching data \\([^)]*\\)\\s*:\\s*", "");
        return first.length() > 300 ? first.substring(0, 300) + "…" : first;
    }

    /** Obtém um recurso binário (página, capa, ícone) servido pelo Suwayomi. */
    public FetchedImage fetchBinary(String path) {
        if (path == null || !path.startsWith("/api/v1/") || path.contains("..") || path.contains("://")) {
            throw new ProviderException(CODE, "Caminho de recurso inválido.");
        }
        limiter.acquire();
        ResponseEntity<byte[]> response = http.execute(CODE, client.get().uri(config.baseUrl() + path)
                .headers(this::authorize)
                .accept(MediaType.ALL).retrieve().toEntity(byte[].class), 1);
        byte[] bytes = response.getBody() == null ? new byte[0] : response.getBody();
        String type = ImageTypes.detect(bytes);
        if (type == null) {
            throw new ProviderException(CODE, "A fonte retornou HTML ou dados inválidos em vez de uma imagem. Tente outra fonte para esta edição.");
        }
        return new FetchedImage(bytes, type);
    }

    private static final Pattern MANGA_THUMBNAIL = Pattern.compile("^/api/v1/manga/(\\d+)/thumbnail$");

    /**
     * Algumas extensões (ex.: HQ Now!) só informam a capa nos detalhes do título; antes disso o Suwayomi
     * responde erro. Nesse caso carrega os detalhes ({@code fetchManga}) e tenta a capa uma única vez.
     */
    public FetchedImage fetchThumbnail(String path) {
        try {
            return fetchBinary(path);
        } catch (ProviderException first) {
            Matcher m = MANGA_THUMBNAIL.matcher(path == null ? "" : path);
            if (!m.matches()) {
                throw first;
            }
            execute(M_FETCH_MANGA, Map.of("id", Integer.parseInt(m.group(1))), true);
            return fetchBinary(path);
        }
    }

    /** Lista de filtros da busca de uma fonte. */
    public JsonNode sourceFilters(String sourceId) {
        return filterCache.get(sourceId, id -> execute(Q_SOURCE_FILTERS, Map.of("id", id)).path("source").path("filters"));
    }

    private void authorize(HttpHeaders headers) {
        if (config.username() != null && !config.username().isBlank()) {
            headers.setBasicAuth(config.username(), config.password() == null ? "" : config.password(), StandardCharsets.UTF_8);
        }
    }

}
