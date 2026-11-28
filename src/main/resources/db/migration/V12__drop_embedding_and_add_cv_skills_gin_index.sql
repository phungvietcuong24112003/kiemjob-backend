-- Migration V12: Loại bỏ trường embedding khỏi bảng cv_analysis và tối ưu GIN index cho skills
-- Đảm bảo tương thích hoàn toàn với PostgreSQL tiêu chuẩn trên AWS RDS (không cần pgvector)

-- 1. Xóa cột embedding nếu tồn tại
ALTER TABLE cv_analysis DROP COLUMN IF EXISTS embedding;

-- 2. Đảm bảo GIN index trên mảng skills trong searchProfile để tối ưu truy vấn sơ lọc nhanh
CREATE INDEX IF NOT EXISTS idx_cv_analysis_skills 
    ON cv_analysis USING gin ((parsed_data -> 'searchProfile' -> 'skills'));
