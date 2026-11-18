-- =====================================================================
-- Migration V8: Thêm bảng lưu lịch sử tương tác việc làm và lịch sử tìm kiếm của ứng viên
-- Phục vụ cho hệ thống gợi ý việc làm (Recommendation) và gợi ý tìm kiếm (Search Suggestion)
-- =====================================================================

-- 1. Bảng lưu tương tác giữa ứng viên và tin tuyển dụng
CREATE TABLE IF NOT EXISTS candidate_job_interactions (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    candidate_id  BIGINT       NOT NULL REFERENCES candidates(id) ON DELETE CASCADE,
    job_id        BIGINT       NOT NULL REFERENCES job_posts(id)  ON DELETE CASCADE,
    action_type   VARCHAR(20)  NOT NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_interactions_action_type 
        CHECK (action_type IN ('VIEW', 'SEARCH_CLICK', 'SAVE', 'APPLY'))
);

CREATE INDEX IF NOT EXISTS idx_interactions_candidate_action_time 
    ON candidate_job_interactions(candidate_id, action_type, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_interactions_candidate_cleanup
    ON candidate_job_interactions(candidate_id, created_at ASC, id ASC);

CREATE INDEX IF NOT EXISTS idx_interactions_job_id 
    ON candidate_job_interactions(job_id);

CREATE INDEX IF NOT EXISTS idx_interactions_created_at 
    ON candidate_job_interactions(created_at DESC);


-- 2. Bảng lưu lịch sử tìm kiếm từ khóa của ứng viên
CREATE TABLE IF NOT EXISTS candidate_search_history (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    candidate_id  BIGINT       NOT NULL REFERENCES candidates(id) ON DELETE CASCADE,
    keyword       VARCHAR(255) NOT NULL,
    searched_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_candidate_search_history 
        UNIQUE (candidate_id, keyword)
);

CREATE INDEX IF NOT EXISTS idx_search_history_candidate_time 
    ON candidate_search_history(candidate_id, searched_at DESC);

CREATE INDEX IF NOT EXISTS idx_search_history_candidate_cleanup
    ON candidate_search_history(candidate_id, searched_at ASC, id ASC);

CREATE INDEX IF NOT EXISTS idx_search_history_keyword 
    ON candidate_search_history(keyword);
