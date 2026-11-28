-- =====================================================================
-- Migration V15: Create cv_job_matches table for AI CV-Job Matching
-- Lưu trữ bền vững kết quả đối chiếu CV và Job, kèm hash phát hiện thay đổi
-- =====================================================================

CREATE TABLE IF NOT EXISTS cv_job_matches (
    id                        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cv_id                     BIGINT       NOT NULL REFERENCES cvs(id) ON DELETE CASCADE,
    job_post_id               BIGINT       NOT NULL REFERENCES job_posts(id) ON DELETE CASCADE,
    application_id            BIGINT       REFERENCES applications(id) ON DELETE SET NULL,
    status                    VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    overall_score             SMALLINT,
    skill_score               SMALLINT,
    experience_score          SMALLINT,
    job_relevance_score       SMALLINT,
    technology_score          SMALLINT,
    education_score           SMALLINT,
    supplementary_skill_score SMALLINT,
    confidence                VARCHAR(20),
    result_json               JSONB,
    cv_hash                   VARCHAR(64)  NOT NULL,
    job_hash                  VARCHAR(64)  NOT NULL,
    algorithm_version         VARCHAR(30)  NOT NULL DEFAULT 'v1-nlp-tfidf',
    error_message             VARCHAR(500),
    created_at                TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_cv_job_matches_cv_job UNIQUE (cv_id, job_post_id),
    CONSTRAINT ck_cv_job_matches_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'SUCCESS', 'FAILED', 'NO_TEXT', 'INSUFFICIENT_DATA')),
    CONSTRAINT ck_cv_job_matches_confidence
        CHECK (confidence IS NULL OR confidence IN ('high', 'medium', 'low')),
    CONSTRAINT ck_cv_job_matches_scores
        CHECK (
            (overall_score IS NULL OR overall_score BETWEEN 0 AND 100) AND
            (skill_score IS NULL OR skill_score BETWEEN 0 AND 100) AND
            (experience_score IS NULL OR experience_score BETWEEN 0 AND 100) AND
            (job_relevance_score IS NULL OR job_relevance_score BETWEEN 0 AND 100) AND
            (technology_score IS NULL OR technology_score BETWEEN 0 AND 100) AND
            (education_score IS NULL OR education_score BETWEEN 0 AND 100) AND
            (supplementary_skill_score IS NULL OR supplementary_skill_score BETWEEN 0 AND 100)
        )
);

CREATE INDEX IF NOT EXISTS idx_cv_job_matches_job_score
    ON cv_job_matches (job_post_id, overall_score DESC);

CREATE INDEX IF NOT EXISTS idx_cv_job_matches_application
    ON cv_job_matches (application_id);
