-- Filtro +18 por título. Fontes "MIXED" (comuns, mas com alguns títulos adultos, ex.: Nexus Mangás) não são
-- escondidas inteiras: cada título delas é conferido pelos gêneros antes de aparecer com o modo +18 desligado.
ALTER TABLE providers ADD COLUMN mixed_content BOOLEAN NOT NULL DEFAULT FALSE;

-- Veredito de cada título conferido (cada título só é conferido uma vez).
CREATE TABLE title_ratings (
    provider_code VARCHAR(120) NOT NULL,
    external_id   VARCHAR(500) NOT NULL,
    adult         BOOLEAN      NOT NULL,
    checked_at    TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (provider_code, external_id)
);
