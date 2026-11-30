-- =====================================================================
-- Migration V25: Bổ sung created_at cho companies và index cho Admin Stats
-- =====================================================================

-- 1. Thêm cột created_at vào bảng companies
ALTER TABLE companies
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;

-- Backfill created_at cho các công ty cũ từ ngày tạo tài khoản recruiter sớm nhất
-- (hoặc ngày đăng tin sớm nhất nếu tin được đăng trước khi V20 chạy)
UPDATE companies c
SET created_at = sub.earliest_ts
FROM (
    SELECT
        c2.id AS company_id,
        LEAST(
            COALESCE(MIN(a.created_at), CURRENT_TIMESTAMP),
            COALESCE(MIN(jp.posted_at), CURRENT_TIMESTAMP)
        ) AS earliest_ts
    FROM companies c2
    LEFT JOIN recruiter r ON r.companyid = c2.id
    LEFT JOIN account a ON a.id = r.account_id
    LEFT JOIN job_posts jp ON jp.company_id = c2.id
    GROUP BY c2.id
) sub
WHERE c.id = sub.company_id
  AND sub.earliest_ts IS NOT NULL;

-- 2. Index phục vụ truy vấn thống kê theo khoảng thời gian (sargable range queries)
CREATE INDEX IF NOT EXISTS idx_companies_created_status
    ON companies (created_at, status);

CREATE INDEX IF NOT EXISTS idx_job_posts_posted_status
    ON job_posts (posted_at, status);

CREATE INDEX IF NOT EXISTS idx_applications_applied_status
    ON applications (applied_at, status);

CREATE INDEX IF NOT EXISTS idx_featured_orders_paid_at
    ON featured_orders (paid_at)
    WHERE status = 'paid' AND refunded_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_job_posting_orders_paid_at
    ON job_posting_orders (paid_at)
    WHERE status = 'paid' AND refund_status = 'NONE';

CREATE INDEX IF NOT EXISTS idx_account_role_created
    ON account (role, created_at);

CREATE INDEX IF NOT EXISTS idx_interactions_action_created
    ON candidate_job_interactions (action_type, created_at);
