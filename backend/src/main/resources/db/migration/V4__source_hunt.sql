-- Caçador de fontes: caçadas (job assíncrono) e avaliação de qualidade de cada fonte de um título.

CREATE TABLE source_hunts (
    id                    UUID PRIMARY KEY,
    content_id            UUID         NOT NULL REFERENCES contents (id) ON DELETE CASCADE,
    status                VARCHAR(20)  NOT NULL,
    total                 INT          NOT NULL DEFAULT 0,
    done                  INT          NOT NULL DEFAULT 0,
    current_source        VARCHAR(200),
    -- Extensões que já estavam instaladas quando a caçada começou: nunca são desinstaladas por ela.
    preinstalled_packages TEXT,
    -- Instaladas pela caçada e ainda sem decisão: desinstaladas ao cancelar ou se o servidor reiniciar no meio.
    temp_packages         TEXT,
    -- Instaladas pela caçada e aprovadas: ficam instaladas para o usuário escolher no ranking.
    kept_packages         TEXT,
    log                   TEXT,
    error                 VARCHAR(1000),
    created_at            TIMESTAMPTZ  NOT NULL,
    started_at            TIMESTAMPTZ,
    finished_at           TIMESTAMPTZ
);

CREATE INDEX ix_source_hunts_content ON source_hunts (content_id, created_at DESC);
-- No máximo uma caçada ativa por título.
CREATE UNIQUE INDEX ux_source_hunts_active ON source_hunts (content_id) WHERE status IN ('PENDING', 'RUNNING');

CREATE TABLE source_evaluations (
    id                UUID PRIMARY KEY,
    content_id        UUID          NOT NULL REFERENCES contents (id) ON DELETE CASCADE,
    provider_code     VARCHAR(120)  NOT NULL,
    pkg_name          VARCHAR(200),
    source_name       VARCHAR(200),
    language          VARCHAR(20),
    external_id       VARCHAR(500)  NOT NULL,
    remote_title      VARCHAR(500),
    score             INT           NOT NULL,
    coverage_score    INT           NOT NULL,
    freshness_score   INT           NOT NULL,
    page_test_score   INT           NOT NULL,
    language_score    INT           NOT NULL,
    latency_score     INT           NOT NULL,
    chapter_count     INT           NOT NULL,
    last_chapter      NUMERIC(10, 3),
    last_update       TIMESTAMPTZ,
    page_test_ok      BOOLEAN       NOT NULL,
    page_test_error   VARCHAR(500),
    latency_ms        INT,
    installed_by_hunt BOOLEAN       NOT NULL DEFAULT FALSE,
    evaluated_at      TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ux_source_evaluations UNIQUE (content_id, provider_code, external_id)
);

CREATE INDEX ix_source_evaluations_content ON source_evaluations (content_id, score DESC);
