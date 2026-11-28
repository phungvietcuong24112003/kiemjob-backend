-- Migration V13: Đặt lại trạng thái dữ liệu phân tích cũ để chuẩn bị chuyển giao sang engine Rule-based v2
-- LƯU Ý: Chỉ chạy migration này khi kích hoạt chuyển đổi hệ thống sang engine mới.

-- 1. Đưa các bản ghi cv_analysis cũ (không phải v2-rule-based) về trạng thái pending để phân tích lại theo chuẩn mới
UPDATE cv_analysis
SET analysis_status = 'pending',
    content_hash = NULL
WHERE prompt_version IS DISTINCT FROM 'v2-rule-based';

-- 2. Tắt chế độ công khai đối với các CV có kết quả phân tích cũ chưa chuẩn hóa
UPDATE cvs
SET is_public = false
WHERE id IN (
    SELECT cv_id 
    FROM cv_analysis 
    WHERE prompt_version IS DISTINCT FROM 'v2-rule-based'
);

-- 3. Tắt công khai đối với các CV đang public nhưng chưa từng có bản phân tích hoàn thành (completed)
UPDATE cvs
SET is_public = false
WHERE is_public = true
  AND id NOT IN (
      SELECT cv_id 
      FROM cv_analysis 
      WHERE analysis_status = 'completed'
  );
