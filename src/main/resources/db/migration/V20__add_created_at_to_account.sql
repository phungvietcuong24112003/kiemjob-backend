-- =====================================================================
-- Migration V20: Bổ sung cột created_at vào bảng account
-- =====================================================================

ALTER TABLE account
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;
