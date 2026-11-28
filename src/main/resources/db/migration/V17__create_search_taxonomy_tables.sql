-- =====================================================================
-- Migration V17: Tạo hệ thống bảng Từ điển Ngành nghề / Chức danh / Kỹ năng
-- Cho phép mở rộng đa ngành nghề bằng dữ liệu (Data-Driven Taxonomy)
-- =====================================================================

CREATE TABLE IF NOT EXISTS search_concepts (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code            VARCHAR(100) NOT NULL UNIQUE,
    concept_type    VARCHAR(20)  NOT NULL,
    canonical_name  VARCHAR(200) NOT NULL,
    category_id     BIGINT       REFERENCES jobs_categories(id) ON DELETE SET NULL,
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,

    CONSTRAINT ck_search_concepts_type
        CHECK (concept_type IN ('DOMAIN', 'ROLE', 'SKILL'))
);

CREATE INDEX IF NOT EXISTS idx_search_concepts_type ON search_concepts (concept_type);
CREATE INDEX IF NOT EXISTS idx_search_concepts_category_id ON search_concepts (category_id);


CREATE TABLE IF NOT EXISTS search_concept_aliases (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    concept_id      BIGINT       NOT NULL REFERENCES search_concepts(id) ON DELETE CASCADE,
    alias_text      VARCHAR(200) NOT NULL,
    alias_folded    VARCHAR(200) NOT NULL,
    alias_compact   VARCHAR(200) NOT NULL,
    match_strength  VARCHAR(20)  NOT NULL DEFAULT 'SYNONYM',

    CONSTRAINT ck_search_alias_strength
        CHECK (match_strength IN ('EXACT', 'SYNONYM', 'ABBREVIATION')),
    CONSTRAINT uq_search_concept_alias
        UNIQUE (concept_id, alias_folded)
);

CREATE INDEX IF NOT EXISTS idx_search_alias_concept_id ON search_concept_aliases (concept_id);
CREATE INDEX IF NOT EXISTS idx_search_alias_folded ON search_concept_aliases (alias_folded);
CREATE INDEX IF NOT EXISTS idx_search_alias_compact ON search_concept_aliases (alias_compact);
CREATE INDEX IF NOT EXISTS idx_search_alias_folded_trgm ON search_concept_aliases USING gin (alias_folded gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_search_alias_compact_trgm ON search_concept_aliases USING gin (alias_compact gin_trgm_ops);


CREATE TABLE IF NOT EXISTS search_concept_relations (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_concept_id  BIGINT        NOT NULL REFERENCES search_concepts(id) ON DELETE CASCADE,
    target_concept_id  BIGINT        NOT NULL REFERENCES search_concepts(id) ON DELETE CASCADE,
    relation_type      VARCHAR(30)   NOT NULL,
    weight             NUMERIC(4, 2) NOT NULL DEFAULT 1.00,

    CONSTRAINT ck_search_relation_type
        CHECK (relation_type IN ('HAS_ROLE', 'EQUIVALENT_ROLE', 'REQUIRES_SKILL', 'RELATED_TO')),
    CONSTRAINT uq_search_concept_relation
        UNIQUE (source_concept_id, target_concept_id, relation_type)
);

CREATE INDEX IF NOT EXISTS idx_search_rel_source ON search_concept_relations (source_concept_id);
CREATE INDEX IF NOT EXISTS idx_search_rel_target ON search_concept_relations (target_concept_id);
