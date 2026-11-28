-- =====================================================================
-- Migration V24: Tự động đồng bộ membership_tier theo total_spending ở tầng DB
-- Đảm bảo dù cập nhật total_spending qua Backend hay SQL trực tiếp thì
-- membership_tier luôn khớp định mức (bronze/silver/gold/platinum/diamond).
-- =====================================================================

CREATE OR REPLACE FUNCTION sync_company_membership_tier()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.total_spending IS NULL OR NEW.total_spending < 500000 THEN
        NEW.membership_tier := 'bronze';
    ELSIF NEW.total_spending < 2000000 THEN
        NEW.membership_tier := 'silver';
    ELSIF NEW.total_spending < 5000000 THEN
        NEW.membership_tier := 'gold';
    ELSIF NEW.total_spending < 10000000 THEN
        NEW.membership_tier := 'platinum';
    ELSE
        NEW.membership_tier := 'diamond';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_sync_company_membership_tier ON companies;
CREATE TRIGGER trg_sync_company_membership_tier
    BEFORE INSERT OR UPDATE OF total_spending ON companies
    FOR EACH ROW
    EXECUTE FUNCTION sync_company_membership_tier();

-- Đồng bộ lại toàn bộ dữ liệu hiện có
UPDATE companies
SET total_spending = COALESCE(total_spending, 0);
