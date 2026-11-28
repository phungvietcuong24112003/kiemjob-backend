-- =====================================================================
-- Migration V18: Seed Từ điển Ngành nghề, Chức danh, Kỹ năng đa ngành
-- Có thể bổ sung trực tiếp qua dữ liệu mà không cần sửa code Java
-- =====================================================================

-- 1. Khái niệm Ngành nghề (DOMAIN) và ánh xạ category_id từ jobs_categories
INSERT INTO search_concepts (code, concept_type, canonical_name, category_id)
VALUES
('DOMAIN_IT', 'DOMAIN', 'Công nghệ thông tin', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'công nghệ thông tin' LIMIT 1)),
('DOMAIN_MARKETING', 'DOMAIN', 'Marketing & Truyền thông', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'marketing' LIMIT 1)),
('DOMAIN_SALES', 'DOMAIN', 'Kinh doanh & Bán hàng', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'nhân viên kinh doanh' LIMIT 1)),
('DOMAIN_ACCOUNTING', 'DOMAIN', 'Kế toán & Kiểm toán', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'kế toán' LIMIT 1)),
('DOMAIN_FINANCE', 'DOMAIN', 'Tài chính & Ngân hàng', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'ngân hàng' LIMIT 1)),
('DOMAIN_HR', 'DOMAIN', 'Nhân sự & Tuyển dụng', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'hành chính nhân sự' LIMIT 1)),
('DOMAIN_ADMIN', 'DOMAIN', 'Hành chính & Văn phòng', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'hành chính nhân sự' LIMIT 1)),
('DOMAIN_DESIGN', 'DOMAIN', 'Thiết kế & Mỹ thuật', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'thiết kế đồ họa' LIMIT 1)),
('DOMAIN_CONSTRUCTION', 'DOMAIN', 'Xây dựng & Kiến trúc', NULL),
('DOMAIN_ENGINEERING', 'DOMAIN', 'Cơ khí & Điện - Điện tử', NULL),
('DOMAIN_HEALTHCARE', 'DOMAIN', 'Y tế & Dược phẩm', NULL),
('DOMAIN_EDUCATION', 'DOMAIN', 'Giáo dục & Đào tạo', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'giáo dục' LIMIT 1)),
('DOMAIN_LOGISTICS', 'DOMAIN', 'Logistics & Xuất nhập khẩu', NULL),
('DOMAIN_HOSPITALITY', 'DOMAIN', 'Du lịch & Khách sạn', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'khách sạn - du lịch' LIMIT 1)),
('DOMAIN_FNB', 'DOMAIN', 'Nhà hàng & Ẩm thực', NULL),
('DOMAIN_MANUFACTURING', 'DOMAIN', 'Sản xuất & Vận hành', NULL),
('DOMAIN_LEGAL', 'DOMAIN', 'Luật & Pháp lý', NULL),
('DOMAIN_REAL_ESTATE', 'DOMAIN', 'Bất động sản', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'bất động sản' LIMIT 1)),
('DOMAIN_CSKH', 'DOMAIN', 'Chăm sóc khách hàng', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'chăm sóc khách hàng' LIMIT 1)),
('DOMAIN_DATA_AI', 'DOMAIN', 'Data & Trí tuệ nhân tạo', NULL)
ON CONFLICT (code) DO NOTHING;

-- 2. Khái niệm Chức danh (ROLE)
INSERT INTO search_concepts (code, concept_type, canonical_name, category_id)
VALUES
-- IT & Data/AI Roles
('ROLE_SOFTWARE_DEV', 'ROLE', 'Software Developer', NULL),
('ROLE_BACKEND_DEV', 'ROLE', 'Backend Developer', NULL),
('ROLE_FRONTEND_DEV', 'ROLE', 'Frontend Developer', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'frontend developer' LIMIT 1)),
('ROLE_FULLSTACK_DEV', 'ROLE', 'Fullstack Developer', (SELECT id FROM jobs_categories WHERE LOWER(name) = 'fullstack developer' LIMIT 1)),
('ROLE_JAVA_DEV', 'ROLE', 'Java Developer', NULL),
('ROLE_SPRING_DEV', 'ROLE', 'Spring Boot Developer', NULL),
('ROLE_NODEJS_DEV', 'ROLE', 'Node.js Developer', NULL),
('ROLE_PYTHON_DEV', 'ROLE', 'Python Developer', NULL),
('ROLE_MOBILE_DEV', 'ROLE', 'Mobile Developer', NULL),
('ROLE_DEVOPS_ENG', 'ROLE', 'DevOps Engineer', NULL),
('ROLE_QA_TESTER', 'ROLE', 'QA / Tester', NULL),
('ROLE_DATA_ANALYST', 'ROLE', 'Data Analyst', NULL),
('ROLE_DATA_ENG', 'ROLE', 'Data Engineer', NULL),
('ROLE_AI_ML_ENG', 'ROLE', 'AI / Machine Learning Engineer', NULL),
-- Marketing Roles
('ROLE_MARKETING_EXEC', 'ROLE', 'Marketing Executive', NULL),
('ROLE_DIGITAL_MKT', 'ROLE', 'Digital Marketing', NULL),
('ROLE_SEO_SPEC', 'ROLE', 'SEO Specialist', NULL),
('ROLE_CONTENT_MKT', 'ROLE', 'Content Marketing', NULL),
('ROLE_SOCIAL_MKT', 'ROLE', 'Social Media Marketing', NULL),
('ROLE_BRAND_MKT', 'ROLE', 'Brand Marketing', NULL),
-- Sales Roles
('ROLE_SALES_EXEC', 'ROLE', 'Nhân viên kinh doanh', NULL),
('ROLE_B2B_SALES', 'ROLE', 'B2B Sales Executive', NULL),
('ROLE_ACCOUNT_EXEC', 'ROLE', 'Account Executive', NULL),
-- Accounting & Finance Roles
('ROLE_ACCOUNTANT', 'ROLE', 'Kế toán viên', NULL),
('ROLE_GENERAL_ACC', 'ROLE', 'Kế toán tổng hợp', NULL),
('ROLE_TAX_ACC', 'ROLE', 'Kế toán thuế', NULL),
('ROLE_CHIEF_ACC', 'ROLE', 'Kế toán trưởng', NULL),
('ROLE_AUDITOR', 'ROLE', 'Kiểm toán viên', NULL),
('ROLE_BANK_STAFF', 'ROLE', 'Chuyên viên ngân hàng', NULL),
-- HR & Admin Roles
('ROLE_HR_EXEC', 'ROLE', 'Chuyên viên nhân sự', NULL),
('ROLE_RECRUITER', 'ROLE', 'Chuyên viên tuyển dụng', NULL),
('ROLE_CB_SPEC', 'ROLE', 'Chuyên viên C&B', NULL),
('ROLE_ADMIN_STAFF', 'ROLE', 'Nhân viên hành chính văn phòng', NULL),
-- Design Roles
('ROLE_GRAPHIC_DESIGN', 'ROLE', 'Thiết kế đồ họa', NULL),
('ROLE_UIUX_DESIGN', 'ROLE', 'UI/UX Designer', NULL),
('ROLE_PRODUCT_DESIGN', 'ROLE', 'Product Designer', NULL),
-- Other Industries Roles
('ROLE_CIVIL_ENG', 'ROLE', 'Kỹ sư xây dựng', NULL),
('ROLE_ARCHITECT', 'ROLE', 'Kiến trúc sư', NULL),
('ROLE_MECH_ENG', 'ROLE', 'Kỹ sư cơ khí', NULL),
('ROLE_ELEC_ENG', 'ROLE', 'Kỹ sư điện - điện tử', NULL),
('ROLE_PHARMACIST', 'ROLE', 'Dược sĩ', NULL),
('ROLE_NURSE_DOCTOR', 'ROLE', 'Bác sĩ / Điều dưỡng', NULL),
('ROLE_TEACHER', 'ROLE', 'Giáo viên / Giảng viên', NULL),
('ROLE_LOGISTICS_SPEC', 'ROLE', 'Chuyên viên Logistics / Xuất nhập khẩu', NULL),
('ROLE_TOUR_HOTEL', 'ROLE', 'Nhân viên Khách sạn - Du lịch', NULL),
('ROLE_CHEF_FNB', 'ROLE', 'Đầu bếp / Quản lý nhà hàng', NULL),
('ROLE_PRODUCTION_SUP', 'ROLE', 'Quản lý sản xuất / Vận hành', NULL),
('ROLE_LAWYER_LEGAL', 'ROLE', 'Chuyên viên pháp lý / Luật sư', NULL),
('ROLE_REAL_ESTATE_SALES', 'ROLE', 'Chuyên viên môi giới bất động sản', NULL),
('ROLE_CSKH_EXEC', 'ROLE', 'Nhân viên chăm sóc khách hàng', NULL)
ON CONFLICT (code) DO NOTHING;

-- 3. Khái niệm Kỹ năng đặc trưng (SKILL)
INSERT INTO search_concepts (code, concept_type, canonical_name, category_id)
VALUES
('SKILL_JAVA', 'SKILL', 'Java', NULL),
('SKILL_SPRING_BOOT', 'SKILL', 'Spring Boot', NULL),
('SKILL_NODEJS', 'SKILL', 'Node.js', NULL),
('SKILL_PYTHON', 'SKILL', 'Python', NULL),
('SKILL_REACT', 'SKILL', 'React', NULL),
('SKILL_POSTGRESQL', 'SKILL', 'PostgreSQL', NULL),
('SKILL_REST_API', 'SKILL', 'REST API', NULL),
('SKILL_DOCKER', 'SKILL', 'Docker', NULL),
('SKILL_CPP', 'SKILL', 'C++', NULL),
('SKILL_CSHARP', 'SKILL', 'C#', NULL),
('SKILL_DOTNET', 'SKILL', '.NET', NULL),
('SKILL_SQL', 'SKILL', 'SQL', NULL),
('SKILL_SEO', 'SKILL', 'SEO', NULL),
('SKILL_GOOGLE_ADS', 'SKILL', 'Google Ads', NULL),
('SKILL_MISA', 'SKILL', 'MISA', NULL),
('SKILL_FIGMA', 'SKILL', 'Figma', NULL),
('SKILL_AUTOCAD', 'SKILL', 'AutoCAD', NULL)
ON CONFLICT (code) DO NOTHING;

-- 4. Aliases (Tên tiếng Việt, Tiếng Anh, Viết tắt, Viết liền)
INSERT INTO search_concept_aliases (concept_id, alias_text, alias_folded, alias_compact, match_strength)
SELECT c.id, v.alias_text, v.alias_folded, v.alias_compact, v.strength
FROM search_concepts c
JOIN (VALUES
    -- DOMAIN_IT
    ('DOMAIN_IT', 'Công nghệ thông tin', 'cong nghe thong tin', 'congnghethongtin', 'EXACT'),
    ('DOMAIN_IT', 'Information Technology', 'information technology', 'informationtechnology', 'SYNONYM'),
    ('DOMAIN_IT', 'IT', 'it', 'it', 'ABBREVIATION'),
    ('DOMAIN_IT', 'CNTT', 'cntt', 'cntt', 'ABBREVIATION'),
    ('DOMAIN_IT', 'Phần mềm', 'phan mem', 'phanmem', 'SYNONYM'),
    ('DOMAIN_IT', 'Software', 'software', 'software', 'SYNONYM'),
    -- DOMAIN_MARKETING
    ('DOMAIN_MARKETING', 'Marketing', 'marketing', 'marketing', 'EXACT'),
    ('DOMAIN_MARKETING', 'Truyền thông', 'truyen thong', 'truyenthong', 'SYNONYM'),
    ('DOMAIN_MARKETING', 'Tiếp thị', 'tiep thi', 'tiepthi', 'SYNONYM'),
    ('DOMAIN_MARKETING', 'MKT', 'mkt', 'mkt', 'ABBREVIATION'),
    -- DOMAIN_SALES
    ('DOMAIN_SALES', 'Kinh doanh', 'kinh doanh', 'kinhdoanh', 'EXACT'),
    ('DOMAIN_SALES', 'Bán hàng', 'ban hang', 'banhang', 'SYNONYM'),
    ('DOMAIN_SALES', 'Sales', 'sales', 'sales', 'SYNONYM'),
    ('DOMAIN_SALES', 'Business Development', 'business development', 'businessdevelopment', 'SYNONYM'),
    ('DOMAIN_SALES', 'BD', 'bd', 'bd', 'ABBREVIATION'),
    -- DOMAIN_ACCOUNTING
    ('DOMAIN_ACCOUNTING', 'Kế toán', 'ke toan', 'ketoan', 'EXACT'),
    ('DOMAIN_ACCOUNTING', 'Accounting', 'accounting', 'accounting', 'SYNONYM'),
    ('DOMAIN_ACCOUNTING', 'Kiểm toán', 'kiem toan', 'kiemtoan', 'SYNONYM'),
    ('DOMAIN_ACCOUNTING', 'Auditing', 'auditing', 'auditing', 'SYNONYM'),
    -- DOMAIN_FINANCE
    ('DOMAIN_FINANCE', 'Tài chính', 'tai chinh', 'taichinh', 'EXACT'),
    ('DOMAIN_FINANCE', 'Ngân hàng', 'ngan hang', 'nganhang', 'SYNONYM'),
    ('DOMAIN_FINANCE', 'Finance', 'finance', 'finance', 'SYNONYM'),
    ('DOMAIN_FINANCE', 'Banking', 'banking', 'banking', 'SYNONYM'),
    -- DOMAIN_HR
    ('DOMAIN_HR', 'Nhân sự', 'nhan su', 'nhansu', 'EXACT'),
    ('DOMAIN_HR', 'Tuyển dụng', 'tuyen dung', 'tuyendung', 'SYNONYM'),
    ('DOMAIN_HR', 'Human Resources', 'human resources', 'humanresources', 'SYNONYM'),
    ('DOMAIN_HR', 'HR', 'hr', 'hr', 'ABBREVIATION'),
    ('DOMAIN_HR', 'Hành chính nhân sự', 'hanh chinh nhan su', 'hanhchinhnhansu', 'SYNONYM'),
    ('DOMAIN_HR', 'HCNS', 'hcns', 'hcns', 'ABBREVIATION'),
    -- DOMAIN_ADMIN
    ('DOMAIN_ADMIN', 'Hành chính', 'hanh chinh', 'hanhchinh', 'EXACT'),
    ('DOMAIN_ADMIN', 'Văn phòng', 'van phong', 'vanphong', 'SYNONYM'),
    ('DOMAIN_ADMIN', 'Admin', 'admin', 'admin', 'SYNONYM'),
    -- DOMAIN_DESIGN
    ('DOMAIN_DESIGN', 'Thiết kế', 'thiet ke', 'thietke', 'EXACT'),
    ('DOMAIN_DESIGN', 'Mỹ thuật', 'my thuat', 'mythuat', 'SYNONYM'),
    ('DOMAIN_DESIGN', 'Design', 'design', 'design', 'SYNONYM'),
    -- DOMAIN_CONSTRUCTION
    ('DOMAIN_CONSTRUCTION', 'Xây dựng', 'xay dung', 'xaydung', 'EXACT'),
    ('DOMAIN_CONSTRUCTION', 'Kiến trúc', 'kien truc', 'kientruc', 'SYNONYM'),
    ('DOMAIN_CONSTRUCTION', 'Construction', 'construction', 'construction', 'SYNONYM'),
    -- DOMAIN_ENGINEERING
    ('DOMAIN_ENGINEERING', 'Cơ khí', 'co khi', 'cokhi', 'EXACT'),
    ('DOMAIN_ENGINEERING', 'Điện - Điện tử', 'dien dien tu', 'diendientu', 'SYNONYM'),
    ('DOMAIN_ENGINEERING', 'Mechanical', 'mechanical', 'mechanical', 'SYNONYM'),
    -- DOMAIN_HEALTHCARE
    ('DOMAIN_HEALTHCARE', 'Y tế', 'y te', 'yte', 'EXACT'),
    ('DOMAIN_HEALTHCARE', 'Dược phẩm', 'duoc pham', 'duocpham', 'SYNONYM'),
    ('DOMAIN_HEALTHCARE', 'Healthcare', 'healthcare', 'healthcare', 'SYNONYM'),
    -- DOMAIN_EDUCATION
    ('DOMAIN_EDUCATION', 'Giáo dục', 'giao duc', 'giaoduc', 'EXACT'),
    ('DOMAIN_EDUCATION', 'Đào tạo', 'dao tao', 'daotao', 'SYNONYM'),
    ('DOMAIN_EDUCATION', 'Education', 'education', 'education', 'SYNONYM'),
    -- DOMAIN_LOGISTICS
    ('DOMAIN_LOGISTICS', 'Logistics', 'logistics', 'logistics', 'EXACT'),
    ('DOMAIN_LOGISTICS', 'Xuất nhập khẩu', 'xuat nhap khau', 'xuatnhapkhau', 'SYNONYM'),
    ('DOMAIN_LOGISTICS', 'XNK', 'xnk', 'xnk', 'ABBREVIATION'),
    ('DOMAIN_LOGISTICS', 'Chuỗi cung ứng', 'chuoi cung ung', 'chuoicungung', 'SYNONYM'),
    ('DOMAIN_LOGISTICS', 'Supply Chain', 'supply chain', 'supplychain', 'SYNONYM'),
    -- DOMAIN_HOSPITALITY
    ('DOMAIN_HOSPITALITY', 'Du lịch', 'du lich', 'dulich', 'EXACT'),
    ('DOMAIN_HOSPITALITY', 'Khách sạn', 'khach san', 'khachsan', 'SYNONYM'),
    ('DOMAIN_HOSPITALITY', 'Hospitality', 'hospitality', 'hospitality', 'SYNONYM'),
    -- DOMAIN_FNB
    ('DOMAIN_FNB', 'Nhà hàng', 'nha hang', 'nhahang', 'EXACT'),
    ('DOMAIN_FNB', 'Ẩm thực', 'am thuc', 'amthuc', 'SYNONYM'),
    ('DOMAIN_FNB', 'F&B', 'f b', 'fb', 'ABBREVIATION'),
    -- DOMAIN_MANUFACTURING
    ('DOMAIN_MANUFACTURING', 'Sản xuất', 'san xuat', 'sanxuat', 'EXACT'),
    ('DOMAIN_MANUFACTURING', 'Vận hành', 'van hanh', 'vanhanh', 'SYNONYM'),
    ('DOMAIN_MANUFACTURING', 'Manufacturing', 'manufacturing', 'manufacturing', 'SYNONYM'),
    -- DOMAIN_LEGAL
    ('DOMAIN_LEGAL', 'Luật', 'luat', 'luat', 'EXACT'),
    ('DOMAIN_LEGAL', 'Pháp lý', 'phap ly', 'phaply', 'SYNONYM'),
    ('DOMAIN_LEGAL', 'Legal', 'legal', 'legal', 'SYNONYM'),
    -- DOMAIN_REAL_ESTATE
    ('DOMAIN_REAL_ESTATE', 'Bất động sản', 'bat dong san', 'batdongsan', 'EXACT'),
    ('DOMAIN_REAL_ESTATE', 'BĐS', 'bds', 'bds', 'ABBREVIATION'),
    ('DOMAIN_REAL_ESTATE', 'Real Estate', 'real estate', 'realestate', 'SYNONYM'),
    -- DOMAIN_CSKH
    ('DOMAIN_CSKH', 'Chăm sóc khách hàng', 'cham soc khach hang', 'chamsockhachhang', 'EXACT'),
    ('DOMAIN_CSKH', 'CSKH', 'cskh', 'cskh', 'ABBREVIATION'),
    ('DOMAIN_CSKH', 'Customer Service', 'customer service', 'customerservice', 'SYNONYM'),
    -- DOMAIN_DATA_AI
    ('DOMAIN_DATA_AI', 'Khoa học dữ liệu', 'khoa hoc du lieu', 'khoahocdulieu', 'EXACT'),
    ('DOMAIN_DATA_AI', 'Data', 'data', 'data', 'SYNONYM'),
    ('DOMAIN_DATA_AI', 'AI', 'ai', 'ai', 'ABBREVIATION'),
    ('DOMAIN_DATA_AI', 'Machine Learning', 'machine learning', 'machinelearning', 'SYNONYM'),
    ('DOMAIN_DATA_AI', 'Trí tuệ nhân tạo', 'tri tue nhan tao', 'trituenhantao', 'SYNONYM'),

    -- ROLES
    ('ROLE_SOFTWARE_DEV', 'Software Developer', 'software developer', 'softwaredeveloper', 'EXACT'),
    ('ROLE_SOFTWARE_DEV', 'Software Engineer', 'software engineer', 'softwareengineer', 'SYNONYM'),
    ('ROLE_SOFTWARE_DEV', 'Lập trình viên', 'lap trinh vien', 'laptrinhvien', 'SYNONYM'),
    ('ROLE_BACKEND_DEV', 'Backend', 'backend', 'backend', 'SYNONYM'),
    ('ROLE_BACKEND_DEV', 'Backend Developer', 'backend developer', 'backenddeveloper', 'EXACT'),
    ('ROLE_BACKEND_DEV', 'Backend Engineer', 'backend engineer', 'backendengineer', 'SYNONYM'),
    ('ROLE_BACKEND_DEV', 'Back-end Developer', 'back end developer', 'backenddeveloper', 'SYNONYM'),
    ('ROLE_BACKEND_DEV', 'Lập trình viên Backend', 'lap trinh vien backend', 'laptrinhvienbackend', 'SYNONYM'),
    ('ROLE_FRONTEND_DEV', 'Frontend', 'frontend', 'frontend', 'SYNONYM'),
    ('ROLE_FRONTEND_DEV', 'Frontend Developer', 'frontend developer', 'frontenddeveloper', 'EXACT'),
    ('ROLE_FRONTEND_DEV', 'Front-end Developer', 'front end developer', 'frontenddeveloper', 'SYNONYM'),
    ('ROLE_FULLSTACK_DEV', 'Fullstack', 'fullstack', 'fullstack', 'SYNONYM'),
    ('ROLE_FULLSTACK_DEV', 'Fullstack Developer', 'fullstack developer', 'fullstackdeveloper', 'EXACT'),
    ('ROLE_FULLSTACK_DEV', 'Full Stack Developer', 'full stack developer', 'fullstackdeveloper', 'SYNONYM'),
    ('ROLE_JAVA_DEV', 'Java Developer', 'java developer', 'javadeveloper', 'EXACT'),
    ('ROLE_JAVA_DEV', 'Java Backend Developer', 'java backend developer', 'javabackenddeveloper', 'SYNONYM'),
    ('ROLE_SPRING_DEV', 'Spring Boot Developer', 'spring boot developer', 'springbootdeveloper', 'EXACT'),
    ('ROLE_NODEJS_DEV', 'Node.js Developer', 'nodejs developer', 'nodejsdeveloper', 'EXACT'),
    ('ROLE_PYTHON_DEV', 'Python Developer', 'python developer', 'pythondeveloper', 'EXACT'),
    ('ROLE_PYTHON_DEV', 'Python Backend Developer', 'python backend developer', 'pythonbackenddeveloper', 'SYNONYM'),
    ('ROLE_MOBILE_DEV', 'Mobile Developer', 'mobile developer', 'mobiledeveloper', 'EXACT'),
    ('ROLE_DEVOPS_ENG', 'DevOps Engineer', 'devops engineer', 'devopsengineer', 'EXACT'),
    ('ROLE_QA_TESTER', 'Tester', 'tester', 'tester', 'EXACT'),
    ('ROLE_QA_TESTER', 'QA', 'qa', 'qa', 'ABBREVIATION'),
    ('ROLE_QA_TESTER', 'QC', 'qc', 'qc', 'ABBREVIATION'),
    ('ROLE_QA_TESTER', 'Software Testing', 'software testing', 'softwaretesting', 'SYNONYM'),
    ('ROLE_DATA_ANALYST', 'Data Analyst', 'data analyst', 'dataanalyst', 'EXACT'),
    ('ROLE_DATA_ANALYST', 'DA', 'da', 'da', 'ABBREVIATION'),
    ('ROLE_DATA_ENG', 'Data Engineer', 'data engineer', 'dataengineer', 'EXACT'),
    ('ROLE_AI_ML_ENG', 'AI Engineer', 'ai engineer', 'aiengineer', 'EXACT'),
    ('ROLE_AI_ML_ENG', 'Machine Learning Engineer', 'machine learning engineer', 'machinelearningengineer', 'SYNONYM'),
    ('ROLE_MARKETING_EXEC', 'Marketing Executive', 'marketing executive', 'marketingexecutive', 'EXACT'),
    ('ROLE_DIGITAL_MKT', 'Digital Marketing', 'digital marketing', 'digitalmarketing', 'EXACT'),
    ('ROLE_SEO_SPEC', 'SEO Specialist', 'seo specialist', 'seospecialist', 'EXACT'),
    ('ROLE_CONTENT_MKT', 'Content Marketing', 'content marketing', 'contentmarketing', 'EXACT'),
    ('ROLE_SOCIAL_MKT', 'Social Media Marketing', 'social media marketing', 'socialmediamarketing', 'EXACT'),
    ('ROLE_BRAND_MKT', 'Brand Marketing', 'brand marketing', 'brandmarketing', 'EXACT'),
    ('ROLE_SALES_EXEC', 'Nhân viên kinh doanh', 'nhan vien kinh doanh', 'nhanvienkinhdoanh', 'EXACT'),
    ('ROLE_SALES_EXEC', 'Chuyên viên kinh doanh', 'chuyen vien kinh doanh', 'chuyenvienkinhdoanh', 'SYNONYM'),
    ('ROLE_B2B_SALES', 'B2B Sales', 'b2b sales', 'b2bsales', 'EXACT'),
    ('ROLE_ACCOUNT_EXEC', 'Account Executive', 'account executive', 'accountexecutive', 'EXACT'),
    ('ROLE_ACCOUNTANT', 'Accountant', 'accountant', 'accountant', 'EXACT'),
    ('ROLE_ACCOUNTANT', 'Kế toán viên', 'ke toan vien', 'ketoanvien', 'SYNONYM'),
    ('ROLE_GENERAL_ACC', 'Kế toán tổng hợp', 'ke toan tong hop', 'ketoantonghop', 'EXACT'),
    ('ROLE_GENERAL_ACC', 'General Accountant', 'general accountant', 'generalaccountant', 'SYNONYM'),
    ('ROLE_TAX_ACC', 'Kế toán thuế', 'ke toan thue', 'ketoanthue', 'EXACT'),
    ('ROLE_CHIEF_ACC', 'Kế toán trưởng', 'ke toan truong', 'ketoantruong', 'EXACT'),
    ('ROLE_CHIEF_ACC', 'Chief Accountant', 'chief accountant', 'chiefaccountant', 'SYNONYM'),
    ('ROLE_AUDITOR', 'Kiểm toán viên', 'kiem toan vien', 'kiemtoanvien', 'EXACT'),
    ('ROLE_AUDITOR', 'Auditor', 'auditor', 'auditor', 'SYNONYM'),
    ('ROLE_HR_EXEC', 'HR Executive', 'hr executive', 'hrexecutive', 'EXACT'),
    ('ROLE_HR_EXEC', 'Chuyên viên nhân sự', 'chuyen vien nhan su', 'chuyenviennhansu', 'SYNONYM'),
    ('ROLE_RECRUITER', 'Recruiter', 'recruiter', 'recruiter', 'EXACT'),
    ('ROLE_RECRUITER', 'Chuyên viên tuyển dụng', 'chuyen vien tuyen dung', 'chuyenvientuyendung', 'SYNONYM'),
    ('ROLE_CB_SPEC', 'C&B', 'c b', 'cb', 'EXACT'),
    ('ROLE_GRAPHIC_DESIGN', 'Thiết kế đồ họa', 'thiet ke do hoa', 'thietkedohoa', 'EXACT'),
    ('ROLE_GRAPHIC_DESIGN', 'Graphic Design', 'graphic design', 'graphicdesign', 'SYNONYM'),
    ('ROLE_UIUX_DESIGN', 'UI/UX Design', 'uiux design', 'uiuxdesign', 'EXACT'),
    ('ROLE_UIUX_DESIGN', 'UI/UX', 'uiux', 'uiux', 'SYNONYM'),
    ('ROLE_PRODUCT_DESIGN', 'Product Design', 'product design', 'productdesign', 'EXACT'),
    ('ROLE_CSKH_EXEC', 'Nhân viên chăm sóc khách hàng', 'nhan vien cham soc khach hang', 'nhanvienchamsockhachhang', 'EXACT')
) AS v(code, alias_text, alias_folded, alias_compact, strength)
ON c.code = v.code
ON CONFLICT (concept_id, alias_folded) DO NOTHING;

-- 5. Quan hệ có kiểm soát (DOMAIN -> HAS_ROLE; ROLE -> EQUIVALENT_ROLE; ROLE -> REQUIRES_SKILL)
INSERT INTO search_concept_relations (source_concept_id, target_concept_id, relation_type, weight)
SELECT s.id, t.id, v.rel_type, v.weight
FROM (VALUES
    -- DOMAIN_IT -> HAS_ROLE
    ('DOMAIN_IT', 'ROLE_SOFTWARE_DEV', 'HAS_ROLE', 0.90),
    ('DOMAIN_IT', 'ROLE_BACKEND_DEV', 'HAS_ROLE', 0.85),
    ('DOMAIN_IT', 'ROLE_FRONTEND_DEV', 'HAS_ROLE', 0.85),
    ('DOMAIN_IT', 'ROLE_FULLSTACK_DEV', 'HAS_ROLE', 0.85),
    ('DOMAIN_IT', 'ROLE_JAVA_DEV', 'HAS_ROLE', 0.80),
    ('DOMAIN_IT', 'ROLE_PYTHON_DEV', 'HAS_ROLE', 0.80),
    ('DOMAIN_IT', 'ROLE_MOBILE_DEV', 'HAS_ROLE', 0.80),
    ('DOMAIN_IT', 'ROLE_DEVOPS_ENG', 'HAS_ROLE', 0.80),
    ('DOMAIN_IT', 'ROLE_QA_TESTER', 'HAS_ROLE', 0.75),

    -- ROLE_BACKEND_DEV -> EQUIVALENT_ROLE (KHÔNG liên kết với Frontend!)
    ('ROLE_BACKEND_DEV', 'ROLE_JAVA_DEV', 'EQUIVALENT_ROLE', 0.90),
    ('ROLE_BACKEND_DEV', 'ROLE_SPRING_DEV', 'EQUIVALENT_ROLE', 0.90),
    ('ROLE_BACKEND_DEV', 'ROLE_NODEJS_DEV', 'EQUIVALENT_ROLE', 0.85),
    ('ROLE_BACKEND_DEV', 'ROLE_PYTHON_DEV', 'EQUIVALENT_ROLE', 0.80),
    -- ROLE_BACKEND_DEV -> REQUIRES_SKILL
    ('ROLE_BACKEND_DEV', 'SKILL_SPRING_BOOT', 'REQUIRES_SKILL', 0.75),
    ('ROLE_BACKEND_DEV', 'SKILL_REST_API', 'REQUIRES_SKILL', 0.75),
    ('ROLE_BACKEND_DEV', 'SKILL_POSTGRESQL', 'REQUIRES_SKILL', 0.65),
    ('ROLE_BACKEND_DEV', 'SKILL_NODEJS', 'REQUIRES_SKILL', 0.70),

    -- SKILL_JAVA -> EQUIVALENT / RELATED
    ('SKILL_JAVA', 'ROLE_JAVA_DEV', 'RELATED_TO', 0.90),
    ('SKILL_JAVA', 'ROLE_SPRING_DEV', 'RELATED_TO', 0.85),
    ('SKILL_JAVA', 'SKILL_SPRING_BOOT', 'RELATED_TO', 0.80),

    -- DOMAIN_MARKETING -> HAS_ROLE
    ('DOMAIN_MARKETING', 'ROLE_MARKETING_EXEC', 'HAS_ROLE', 0.90),
    ('DOMAIN_MARKETING', 'ROLE_DIGITAL_MKT', 'HAS_ROLE', 0.90),
    ('DOMAIN_MARKETING', 'ROLE_SEO_SPEC', 'HAS_ROLE', 0.85),
    ('DOMAIN_MARKETING', 'ROLE_CONTENT_MKT', 'HAS_ROLE', 0.85),
    ('DOMAIN_MARKETING', 'ROLE_SOCIAL_MKT', 'HAS_ROLE', 0.85),
    ('DOMAIN_MARKETING', 'ROLE_BRAND_MKT', 'HAS_ROLE', 0.85),

    -- DOMAIN_ACCOUNTING -> HAS_ROLE
    ('DOMAIN_ACCOUNTING', 'ROLE_ACCOUNTANT', 'HAS_ROLE', 0.90),
    ('DOMAIN_ACCOUNTING', 'ROLE_GENERAL_ACC', 'HAS_ROLE', 0.90),
    ('DOMAIN_ACCOUNTING', 'ROLE_TAX_ACC', 'HAS_ROLE', 0.85),
    ('DOMAIN_ACCOUNTING', 'ROLE_CHIEF_ACC', 'HAS_ROLE', 0.85),
    ('DOMAIN_ACCOUNTING', 'ROLE_AUDITOR', 'HAS_ROLE', 0.80),

    -- DOMAIN_HR -> HAS_ROLE
    ('DOMAIN_HR', 'ROLE_HR_EXEC', 'HAS_ROLE', 0.90),
    ('DOMAIN_HR', 'ROLE_RECRUITER', 'HAS_ROLE', 0.85),
    ('DOMAIN_HR', 'ROLE_CB_SPEC', 'HAS_ROLE', 0.80),

    -- DOMAIN_DESIGN -> HAS_ROLE
    ('DOMAIN_DESIGN', 'ROLE_GRAPHIC_DESIGN', 'HAS_ROLE', 0.90),
    ('DOMAIN_DESIGN', 'ROLE_UIUX_DESIGN', 'HAS_ROLE', 0.85),
    ('DOMAIN_DESIGN', 'ROLE_PRODUCT_DESIGN', 'HAS_ROLE', 0.85),

    -- DOMAIN_SALES -> HAS_ROLE
    ('DOMAIN_SALES', 'ROLE_SALES_EXEC', 'HAS_ROLE', 0.90),
    ('DOMAIN_SALES', 'ROLE_B2B_SALES', 'HAS_ROLE', 0.85),
    ('DOMAIN_SALES', 'ROLE_ACCOUNT_EXEC', 'HAS_ROLE', 0.80),

    -- DOMAIN_DATA_AI -> HAS_ROLE
    ('DOMAIN_DATA_AI', 'ROLE_DATA_ANALYST', 'HAS_ROLE', 0.90),
    ('DOMAIN_DATA_AI', 'ROLE_DATA_ENG', 'HAS_ROLE', 0.90),
    ('DOMAIN_DATA_AI', 'ROLE_AI_ML_ENG', 'HAS_ROLE', 0.90),

    -- DOMAIN_CSKH -> HAS_ROLE
    ('DOMAIN_CSKH', 'ROLE_CSKH_EXEC', 'HAS_ROLE', 0.90)
) AS v(src_code, tgt_code, rel_type, weight)
JOIN search_concepts s ON s.code = v.src_code
JOIN search_concepts t ON t.code = v.tgt_code
ON CONFLICT (source_concept_id, target_concept_id, relation_type) DO NOTHING;
