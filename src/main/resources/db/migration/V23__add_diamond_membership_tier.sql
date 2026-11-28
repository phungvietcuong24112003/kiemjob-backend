-- =====================================================================
-- Migration V23: Bổ sung thứ hạng thành viên Diamond (Kim cương >= 10.000.000 VNĐ)
-- và đồng bộ lại membership_tier theo total_spending hiện có
-- =====================================================================

ALTER TABLE companies DROP CONSTRAINT IF EXISTS ck_companies_membership_tier;
ALTER TABLE companies
    ADD CONSTRAINT ck_companies_membership_tier
    CHECK (membership_tier::text = ANY (ARRAY[
        'bronze'::character varying,
        'silver'::character varying,
        'gold'::character varying,
        'platinum'::character varying,
        'diamond'::character varying
    ]::text[]));

UPDATE companies
SET membership_tier = CASE
    WHEN total_spending >= 10000000 THEN 'diamond'
    WHEN total_spending >= 5000000 THEN 'platinum'
    WHEN total_spending >= 2000000 THEN 'gold'
    WHEN total_spending >= 500000 THEN 'silver'
    ELSE 'bronze'
END
WHERE membership_tier IS DISTINCT FROM CASE
    WHEN total_spending >= 10000000 THEN 'diamond'
    WHEN total_spending >= 5000000 THEN 'platinum'
    WHEN total_spending >= 2000000 THEN 'gold'
    WHEN total_spending >= 500000 THEN 'silver'
    ELSE 'bronze'
END;
