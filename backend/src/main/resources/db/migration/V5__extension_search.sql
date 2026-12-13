-- Busca em todas as extensões: o usuário digita um nome e o MangaVerse procura nas fontes instaladas e nas
-- extensões ainda não instaladas (instala, pesquisa, testa a leitura e desinstala). Reaproveita a fila e a
-- limpeza das caçadas: uma busca é uma caçada sem título da biblioteca (content_id nulo) e com o texto pesquisado.

ALTER TABLE source_hunts ALTER COLUMN content_id DROP NOT NULL;
ALTER TABLE source_hunts ADD COLUMN query VARCHAR(300);
ALTER TABLE source_hunts ADD COLUMN candidate_limit INT;
ALTER TABLE source_hunts ADD CONSTRAINT ck_source_hunts_kind CHECK (content_id IS NOT NULL OR query IS NOT NULL);

-- No máximo uma busca em extensões ativa por vez.
CREATE UNIQUE INDEX ux_extension_search_active ON source_hunts ((content_id IS NULL))
    WHERE content_id IS NULL AND status IN ('PENDING', 'RUNNING');

CREATE TABLE extension_search_results (
    id              UUID PRIMARY KEY,
    search_id       UUID          NOT NULL REFERENCES source_hunts (id) ON DELETE CASCADE,
    provider_code   VARCHAR(120)  NOT NULL,
    external_id     VARCHAR(500)  NOT NULL,
    pkg_name        VARCHAR(200),
    extension_name  VARCHAR(200),
    icon_url        VARCHAR(1000),
    source_name     VARCHAR(200),
    language        VARCHAR(20),
    remote_title    VARCHAR(500),
    cover_url       VARCHAR(2000),
    -- Quão parecido o título encontrado é com o pesquisado (0 a 1; 1 = igual).
    match_score     NUMERIC(4, 3) NOT NULL,
    score           INT           NOT NULL,
    coverage_score  INT           NOT NULL,
    freshness_score INT           NOT NULL,
    page_test_score INT           NOT NULL,
    language_score  INT           NOT NULL,
    latency_score   INT           NOT NULL,
    chapter_count   INT           NOT NULL,
    last_chapter    NUMERIC(10, 3),
    last_update     TIMESTAMPTZ,
    page_test_ok    BOOLEAN       NOT NULL,
    page_test_error VARCHAR(500),
    latency_ms      INT,
    -- A extensão já estava instalada quando a busca começou.
    was_installed   BOOLEAN       NOT NULL,
    evaluated_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ux_extension_search_results UNIQUE (search_id, provider_code, external_id)
);

CREATE INDEX ix_extension_search_results ON extension_search_results (search_id, score DESC);
