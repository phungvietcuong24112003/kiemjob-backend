-- =====================================================================
-- Migration V19: Bảng tài liệu tìm kiếm job_post_search_docs + Backfill
-- Tách biệt chỉ mục tìm kiếm tổng hợp đa bảng giúp truy vấn nhanh với GIN
-- =====================================================================

CREATE TABLE IF NOT EXISTS job_post_search_docs (
    job_post_id             BIGINT    PRIMARY KEY REFERENCES job_posts(id) ON DELETE CASCADE,
    title_folded            TEXT      NOT NULL DEFAULT '',
    title_compact           TEXT      NOT NULL DEFAULT '',
    category_folded         TEXT      NOT NULL DEFAULT '',
    category_compact        TEXT      NOT NULL DEFAULT '',
    skills_folded           TEXT      NOT NULL DEFAULT '',
    skills_compact          TEXT      NOT NULL DEFAULT '',
    specializations_folded  TEXT      NOT NULL DEFAULT '',
    company_folded          TEXT      NOT NULL DEFAULT '',
    details_folded          TEXT      NOT NULL DEFAULT '',
    search_vector           TSVECTOR,
    updated_at              TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_job_search_docs_vector
    ON job_post_search_docs USING gin (search_vector);

CREATE INDEX IF NOT EXISTS idx_job_search_docs_title_folded_trgm
    ON job_post_search_docs USING gin (title_folded gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_job_search_docs_title_compact_trgm
    ON job_post_search_docs USING gin (title_compact gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_job_search_docs_skills_compact_trgm
    ON job_post_search_docs USING gin (skills_compact gin_trgm_ops);

-- Backfill toàn bộ dữ liệu bài đăng hiện có
INSERT INTO job_post_search_docs (
    job_post_id,
    title_folded,
    title_compact,
    category_folded,
    category_compact,
    skills_folded,
    skills_compact,
    specializations_folded,
    company_folded,
    details_folded,
    search_vector,
    updated_at
)
SELECT
    jp.id,
    COALESCE(LOWER(TRIM(regexp_replace(immutable_unaccent(jp.title), '\s+', ' ', 'g'))), ''),
    COALESCE(LOWER(regexp_replace(immutable_unaccent(jp.title), '[^a-zA-Z0-9]+', '', 'g')), ''),
    COALESCE(LOWER(TRIM(regexp_replace(immutable_unaccent(COALESCE(jc.name, '')), '\s+', ' ', 'g'))), ''),
    COALESCE(LOWER(regexp_replace(immutable_unaccent(COALESCE(jc.name, '')), '[^a-zA-Z0-9]+', '', 'g')), ''),
    COALESCE(sk.skills_folded, ''),
    COALESCE(sk.skills_compact, ''),
    COALESCE(sp.specs_folded, ''),
    COALESCE(LOWER(TRIM(regexp_replace(immutable_unaccent(COALESCE(c.name, '')), '\s+', ' ', 'g'))), ''),
    COALESCE(dt.details_folded, ''),
    setweight(to_tsvector('simple', COALESCE(LOWER(immutable_unaccent(jp.title)), '')), 'A') ||
    setweight(to_tsvector('simple', COALESCE(sk.skills_folded, '') || ' ' || COALESCE(sp.specs_folded, '')), 'B') ||
    setweight(to_tsvector('simple', COALESCE(LOWER(immutable_unaccent(COALESCE(jc.name, ''))), '') || ' ' || COALESCE(LOWER(immutable_unaccent(COALESCE(c.name, ''))), '')), 'C') ||
    setweight(to_tsvector('simple', COALESCE(dt.details_folded, '')), 'D'),
    CURRENT_TIMESTAMP
FROM job_posts jp
LEFT JOIN jobs_categories jc ON jc.id = jp.category_id
LEFT JOIN companies c ON c.id = jp.company_id
LEFT JOIN LATERAL (
    SELECT
        LOWER(TRIM(regexp_replace(immutable_unaccent(string_agg(s.name || ' ' || COALESCE(js.description, ''), ' ')), '\s+', ' ', 'g'))) AS skills_folded,
        LOWER(regexp_replace(immutable_unaccent(string_agg(s.name, '')), '[^a-zA-Z0-9]+', '', 'g')) AS skills_compact
    FROM job_skills js
    JOIN skill s ON s.id = js.skill_id
    WHERE js.jobid = jp.id
) sk ON TRUE
LEFT JOIN LATERAL (
    SELECT
        LOWER(TRIM(regexp_replace(immutable_unaccent(string_agg(jsp.name, ' ')), '\s+', ' ', 'g'))) AS specs_folded
    FROM job_post_specializations jps
    JOIN job_specializations jsp ON jsp.id = jps.specialization_id
    WHERE jps.job_post_id = jp.id
) sp ON TRUE
LEFT JOIN LATERAL (
    SELECT
        LOWER(TRIM(regexp_replace(immutable_unaccent(string_agg(jd.title || ' ' || COALESCE(jd.content, ''), ' ')), '\s+', ' ', 'g'))) AS details_folded
    FROM job_details jd
    WHERE jd.jobid = jp.id
) dt ON TRUE
ON CONFLICT (job_post_id) DO NOTHING;
