-- =====================================================================
-- Migration V16: Bật extension unaccent, pg_trgm và hàm immutable_unaccent
-- Hỗ trợ chuẩn hóa tiếng Việt (bao gồm đ/Đ) và tìm kiếm mờ trên PostgreSQL
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Wrapper IMMUTABLE để sử dụng an toàn trong Index và Generated Column
CREATE OR REPLACE FUNCTION immutable_unaccent(input_text TEXT)
RETURNS TEXT
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
STRICT
AS $$
    SELECT public.unaccent('public.unaccent', translate(input_text, 'đĐ', 'dD'));
$$;
