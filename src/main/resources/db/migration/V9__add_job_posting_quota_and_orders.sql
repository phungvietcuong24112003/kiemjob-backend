-- ===================================================================
-- KIEMJOB DATABASE MIGRATION V9: JOB POSTING QUOTA & PAID ORDERS (V6)
-- Schema tương thích chuẩn xác: account(id), recruiter(id), companies(id), job_posts(id)
-- ===================================================================

-- 1. Bổ sung các cột mới vào bảng job_posts
ALTER TABLE job_posts 
ADD COLUMN IF NOT EXISTS posting_type VARCHAR(10) NOT NULL DEFAULT 'FREE';

ALTER TABLE job_posts 
ADD COLUMN IF NOT EXISTS moderation_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT';

ALTER TABLE job_posts 
ADD COLUMN IF NOT EXISTS rejection_reason TEXT;

ALTER TABLE job_posts 
ADD COLUMN IF NOT EXISTS duration_days INTEGER;

ALTER TABLE job_posts 
ADD COLUMN IF NOT EXISTS paid_until TIMESTAMP;

-- 2. Đảm bảo ràng buộc hợp lệ cho posting_type và moderation_status
DO $$ 
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_job_posts_posting_type') THEN
        ALTER TABLE job_posts 
        ADD CONSTRAINT ck_job_posts_posting_type 
        CHECK (posting_type IN ('FREE', 'PAID'));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_job_posts_moderation_status') THEN
        ALTER TABLE job_posts 
        ADD CONSTRAINT ck_job_posts_moderation_status 
        CHECK (moderation_status IN ('DRAFT', 'PENDING_REVIEW', 'APPROVED', 'REJECTED', 'SUSPENDED'));
    END IF;
END $$;

-- 3. MIGRATION DỮ LIỆU CŨ THÔNG MINH DỰA TRÊN BẢN GHI KIỂM DUYỆT MỚI NHẤT
UPDATE job_posts 
SET moderation_status = 'APPROVED' 
WHERE status = 'open';

WITH latest_moderations AS (
    SELECT DISTINCT ON (job_id) 
        job_id, 
        moderation_status,
        reviewed_by,
        reviewed_at
    FROM job_moderations
    ORDER BY job_id, created_at DESC, id DESC
)
UPDATE job_posts j
SET moderation_status = CASE 
    -- Admin đã chính thức approved (reviewed_by không null và status là approved)
    WHEN lm.moderation_status = 'approved' AND lm.reviewed_by IS NOT NULL THEN 'APPROVED'
    -- Admin đã rejected (reviewed_by không null và status là rejected)
    WHEN lm.moderation_status = 'rejected' AND lm.reviewed_by IS NOT NULL THEN 'REJECTED'
    -- AI passed, pending_review hoặc error -> Chưa có Admin duyệt -> PENDING_REVIEW
    WHEN lm.moderation_status IN ('passed', 'pending_review', 'error') THEN 'PENDING_REVIEW'
    ELSE 'DRAFT'
END
FROM latest_moderations lm
WHERE j.id = lm.job_id AND j.status != 'open';

-- 4. BẢNG job_posting_orders: Quản lý đơn hàng đăng tin trả phí với 3 trục trạng thái độc lập
CREATE TABLE IF NOT EXISTS job_posting_orders (
    id BIGSERIAL PRIMARY KEY,
    job_post_id BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    recruiter_id BIGINT NOT NULL,
    order_type VARCHAR(20) NOT NULL DEFAULT 'NEW_POST', -- NEW_POST, RENEWAL
    duration_days INTEGER NOT NULL CHECK (duration_days >= 3 AND duration_days <= 90),
    price_per_day BIGINT NOT NULL DEFAULT 1000,
    total_amount BIGINT NOT NULL,
    verified_amount BIGINT,                         -- Số tiền thực tế VNPAY xác nhận
    
    -- TRỤC 1: TRẠNG THÁI THANH TOÁN
    status VARCHAR(20) NOT NULL DEFAULT 'pending', 
    
    -- TRỤC 2: TRẠNG THÁI ĐỐI SOÁT
    reconciliation_status VARCHAR(30) NOT NULL DEFAULT 'NONE',
    
    -- TRỤC 3: TRẠNG THÁI HOÀN TIỀN
    refund_status VARCHAR(20) NOT NULL DEFAULT 'NONE',

    payment_method VARCHAR(20) DEFAULT 'vnpay',
    payment_deadline TIMESTAMP NOT NULL,           -- Hạn thanh toán đơn hàng (48h)
    vnp_txn_ref VARCHAR(100),                      -- Unique mã tham chiếu gửi sang VNPay
    vnp_transaction_no VARCHAR(100),               -- Unique mã giao dịch VNPay
    vnp_bank_code VARCHAR(20),
    vnp_pay_date VARCHAR(20),
    idempotency_key VARCHAR(100) UNIQUE,
    admin_approved_by BIGINT,
    approved_at TIMESTAMP,
    paid_at TIMESTAMP,
    
    -- CÁC TRƯỜNG AUDIT CHO KÍCH HOẠT THỦ CÔNG
    admin_activated_by BIGINT,
    admin_activated_at TIMESTAMP,
    activation_reason TEXT,
    display_start_at TIMESTAMP,

    -- CÁC TRƯỜNG AUDIT CHO HOÀN TIỀN & ĐỐI SOÁT
    refund_amount BIGINT,
    refund_reason TEXT,
    refunded_at TIMESTAMP,
    reconciliation_notes TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_jpo_job_post FOREIGN KEY (job_post_id) REFERENCES job_posts(id) ON DELETE RESTRICT,
    CONSTRAINT fk_jpo_company FOREIGN KEY (company_id) REFERENCES companies(id) ON DELETE RESTRICT,
    CONSTRAINT fk_jpo_recruiter FOREIGN KEY (recruiter_id) REFERENCES recruiter(id) ON DELETE RESTRICT,
    CONSTRAINT fk_jpo_admin FOREIGN KEY (admin_approved_by) REFERENCES account(id) ON DELETE SET NULL,
    CONSTRAINT fk_jpo_admin_activated FOREIGN KEY (admin_activated_by) REFERENCES account(id) ON DELETE SET NULL,
    CONSTRAINT ck_jpo_order_type CHECK (order_type IN ('NEW_POST', 'RENEWAL')),
    CONSTRAINT ck_jpo_status CHECK (status IN ('pending', 'paid', 'cancelled', 'failed')),
    CONSTRAINT ck_jpo_reconciliation CHECK (reconciliation_status IN (
        'NONE', 'PAID_AFTER_EXPIRED', 'INVALID_PAY_DATE', 'AMOUNT_MISMATCH', 
        'DUPLICATE_TRANSACTION', 'MANUAL_REVIEW_REQUIRED', 
        'RECONCILED_ACTIVATED', 'RECONCILED_REFUNDED', 'RECONCILED_REJECTED'
    )),
    CONSTRAINT ck_jpo_refund CHECK (refund_status IN ('NONE', 'REFUND_PENDING', 'REFUNDED', 'REFUND_REJECTED')),
    -- BẢO VỆ DB: KHÔNG HOÀN TIỀN KHI ĐƠN ĐANG KÍCH HOẠT THÀNH CÔNG BÌNH THƯỜNG
    CONSTRAINT ck_jpo_no_refund_when_active CHECK (
        (refund_status IN ('NONE', 'REFUND_REJECTED')) OR (reconciliation_status != 'NONE')
    )
);

-- RÀNG BUỘC UNIQUE TOÀN CỤC CHỐNG DÙNG LẠI MÃ GIAO DỊCH VNPAY (Xuyên suốt vòng đời đơn)
CREATE UNIQUE INDEX IF NOT EXISTS uq_jpo_vnp_transaction_no 
ON job_posting_orders (vnp_transaction_no) 
WHERE vnp_transaction_no IS NOT NULL;

-- RÀNG BUỘC UNIQUE MÃ THAM CHIẾU GIAO DỊCH
CREATE UNIQUE INDEX IF NOT EXISTS uq_jpo_vnp_txn_ref 
ON job_posting_orders (vnp_txn_ref) 
WHERE vnp_txn_ref IS NOT NULL;

-- RÀNG BUỘC DB CHỐNG TẠO NHIỀU ĐƠN PENDING CHO CÙNG 1 TIN (PARTIAL UNIQUE INDEX)
CREATE UNIQUE INDEX IF NOT EXISTS uq_jpo_one_pending_per_job 
ON job_posting_orders (job_post_id) 
WHERE status = 'pending';

-- 5. Chỉ mục tối ưu hóa hiệu năng
CREATE INDEX IF NOT EXISTS idx_job_posts_quota_count 
ON job_posts (company_id, posting_type, status, moderation_status);

CREATE INDEX IF NOT EXISTS idx_job_posts_paid_until 
ON job_posts (paid_until);

CREATE INDEX IF NOT EXISTS idx_jpo_job_post_id ON job_posting_orders (job_post_id);
CREATE INDEX IF NOT EXISTS idx_jpo_company_id ON job_posting_orders (company_id);
CREATE INDEX IF NOT EXISTS idx_jpo_status_deadline ON job_posting_orders (status, payment_deadline);
