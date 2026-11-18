-- =====================================================
-- 10. BẢNG THÔNG BÁO HỆ THỐNG CHO WEB (NOTIFICATIONS)
-- Dành cho thông báo hồ sơ, phỏng vấn, duyệt tin, thanh toán
-- =====================================================
CREATE TABLE IF NOT EXISTS notifications (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id  BIGINT                 NOT NULL REFERENCES account(id) ON DELETE CASCADE,
    title       VARCHAR(255)           NOT NULL,
    content     TEXT                   NOT NULL,
    type        VARCHAR(50)            NOT NULL,
    ref_id      BIGINT,
    is_read     BOOLEAN                NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP              NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at     TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_notifications_account_created ON notifications(account_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_notifications_account_unread ON notifications(account_id, is_read);
