-- =====================================================================
-- Migration V22: Hỗ trợ Xóa mềm Doanh nghiệp (Soft Delete) & Bảo vệ lịch sử
-- 1. Bổ sung deleted_at, deleted_by vào bảng companies
-- 2. Mở rộng CHECK constraint ck_companies_status cho phép 'deleted'
-- 3. Đổi ON DELETE của applications.jobpost_id, interviews.application_id,
--    và calls.conversation_id từ CASCADE sang RESTRICT để bảo vệ dữ liệu lịch sử
-- =====================================================================

ALTER TABLE companies
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP WITHOUT TIME ZONE NULL,
    ADD COLUMN IF NOT EXISTS deleted_by BIGINT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_companies_deleted_by'
    ) THEN
        ALTER TABLE companies
            ADD CONSTRAINT fk_companies_deleted_by
            FOREIGN KEY (deleted_by) REFERENCES account(id) ON DELETE SET NULL;
    END IF;
END $$;

-- Mở rộng ck_companies_status để chấp nhận 'deleted'
ALTER TABLE companies DROP CONSTRAINT IF EXISTS ck_companies_status;
ALTER TABLE companies
    ADD CONSTRAINT ck_companies_status
    CHECK (status::text = ANY (ARRAY['pending'::character varying, 'approved'::character varying, 'deleted'::character varying]::text[]));

CREATE INDEX IF NOT EXISTS idx_companies_deleted_at
    ON companies (deleted_at)
    WHERE deleted_at IS NOT NULL;

-- Bảo toàn lịch sử ứng tuyển: không cho phép xóa cứng job_posts khi còn applications
ALTER TABLE applications DROP CONSTRAINT IF EXISTS applications_jobpost_id_fkey;
ALTER TABLE applications
    ADD CONSTRAINT applications_jobpost_id_fkey
    FOREIGN KEY (jobpost_id) REFERENCES job_posts(id) ON DELETE RESTRICT;

-- Bảo toàn lịch sử phỏng vấn: không cho phép xóa cứng applications khi còn interviews
ALTER TABLE interviews DROP CONSTRAINT IF EXISTS interviews_application_id_fkey;
ALTER TABLE interviews
    ADD CONSTRAINT interviews_application_id_fkey
    FOREIGN KEY (application_id) REFERENCES applications(id) ON DELETE RESTRICT;

-- Bảo toàn lịch sử cuộc gọi cùng với hội thoại
ALTER TABLE calls DROP CONSTRAINT IF EXISTS calls_conversation_id_fkey;
ALTER TABLE calls
    ADD CONSTRAINT calls_conversation_id_fkey
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE RESTRICT;
