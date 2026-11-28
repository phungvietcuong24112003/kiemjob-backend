-- =====================================================================
-- Migration V21: Bổ sung cột required_skills (JSONB) vào bảng job_posts
-- - Mặc định mảng rỗng '[]'::jsonb cho các bài đăng cũ và bài đăng mới không khai báo
-- - CHECK constraint an toàn với CASE WHEN (tránh gọi jsonb_array_length trên non-array)
-- - Không tạo GIN index dư thừa vì tìm kiếm sử dụng job_post_search_docs
-- =====================================================================

ALTER TABLE job_posts
    ADD COLUMN IF NOT EXISTS required_skills JSONB NOT NULL DEFAULT '[]'::jsonb;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_job_posts_required_skills_valid'
    ) THEN
        ALTER TABLE job_posts
            ADD CONSTRAINT ck_job_posts_required_skills_valid
            CHECK (
                CASE
                    WHEN jsonb_typeof(required_skills) = 'array'
                    THEN jsonb_array_length(required_skills) <= 15
                    ELSE FALSE
                END
            );
    END IF;
END $$;
