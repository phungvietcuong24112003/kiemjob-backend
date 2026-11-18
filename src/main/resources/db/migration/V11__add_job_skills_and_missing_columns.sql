-- =====================================================
-- V11: BỔ SUNG CẤU TRÚC ĐỒNG BỘ JPA ENTITIES & DATABASE
-- 1. Bảng job_skills (Khớp với JobSkill.java)
-- 2. Cột job_id trong bảng featured_orders (Khớp với FeaturedOrder.java)
-- 3. Cột membership_tier & total_spending trong bảng companies (Khớp với Company.java)
-- =====================================================

-- 1. Bảng kỹ năng tin tuyển dụng (job_skills)
CREATE TABLE IF NOT EXISTS job_skills (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    jobid       BIGINT NOT NULL REFERENCES job_posts(id) ON DELETE CASCADE,
    skill_id    BIGINT NOT NULL REFERENCES skill(id) ON DELETE RESTRICT,
    description TEXT,

    CONSTRAINT uq_job_skills UNIQUE (jobid, skill_id)
);

CREATE INDEX IF NOT EXISTS idx_job_skills_skill_id ON job_skills(skill_id);
CREATE INDEX IF NOT EXISTS idx_job_skills_jobid ON job_skills(jobid);

-- 2. Bổ sung cột job_id cho bảng featured_orders
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns 
        WHERE table_name = 'featured_orders' AND column_name = 'job_id'
    ) THEN
        ALTER TABLE featured_orders ADD COLUMN job_id BIGINT REFERENCES job_posts(id) ON DELETE SET NULL;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_featured_orders_job ON featured_orders(job_id);

-- 3. Bổ sung cột membership_tier & total_spending cho bảng companies
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns 
        WHERE table_name = 'companies' AND column_name = 'total_spending'
    ) THEN
        ALTER TABLE companies ADD COLUMN total_spending BIGINT NOT NULL DEFAULT 0;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns 
        WHERE table_name = 'companies' AND column_name = 'membership_tier'
    ) THEN
        ALTER TABLE companies ADD COLUMN membership_tier VARCHAR(20) NOT NULL DEFAULT 'STANDARD';
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_companies_membership_tier ON companies(membership_tier);
