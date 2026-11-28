package com.kiemjob.backend.service.cvparser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("CvParser Benchmark & Accuracy Test Suite (15 CV Dataset)")
public class CvParserBenchmarkTest {

    private RuleBasedCvAnalysisService analysisService;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        // Cung cấp objectMapper, các dependency khác null vì parseCvText chỉ dùng thuần core engine
        analysisService = new RuleBasedCvAnalysisService(
                null, null, null, null, null, objectMapper, null,
                null, null, null, null, null, null, null, null, null, null
        );
    }

    record BenchmarkCv(
            String id,
            String candidateName,
            String title,
            String text,
            List<String> expectedSkills,
            double expectedMinYears,
            double expectedMaxYears,
            String expectedEducationLevel
    ) {}

    private List<BenchmarkCv> build15CvDataset() {
        List<BenchmarkCv> dataset = new ArrayList<>();

        // ==========================================
        // 10 DEV CVS (Thực tế tuyển dụng Việt Nam)
        // ==========================================

        // CV 1: Java Backend Engineer
        dataset.add(new BenchmarkCv(
                "CV_01",
                "Nguyễn Văn An",
                "Senior Java Backend Engineer",
                """
                NGUYỄN VĂN AN - HÀ NỘI
                Email: an.nguyen@example.com | Điện thoại: 0987654321
                
                MỤC TIÊU NGHỀ NGHIỆP
                Kỹ sư phần mềm có hơn 5 năm kinh nghiệm chuyên sâu về backend Java, Spring Boot, Microservices và cơ sở dữ liệu phân tán.
                
                KINH NGHIỆM LÀM VIỆC
                06/2021 đến 12/2023: Senior Java Developer - VNG Corporation
                - Thiết kế kiến trúc Microservices xử lý thanh toán hàng triệu transaction mỗi ngày bằng Spring Boot và Apache Kafka.
                - Tối ưu hóa truy vấn PostgreSQL, caching dữ liệu với Redis.
                - Triển khai container hóa hệ thống bằng Docker và CI/CD.
                
                01/2019 đến 05/2021: Java Developer - FPT Software
                - Phát triển RESTful API cho đối tác ngân hàng bằng Java, Spring Boot.
                - Sử dụng Git, JUnit và cơ sở dữ liệu MySQL, PostgreSQL.
                
                HỌC VẤN
                Đại học Bách Khoa Hà Nội
                Kỹ sư Công nghệ Thông tin (2014 - 2018) - Tốt nghiệp loại Giỏi
                
                KỸ NĂNG CHUYÊN MÔN
                Java, Spring Boot, PostgreSQL, Docker, Redis, Kafka, REST API, Git, Microservices
                """,
                List.of("java", "spring boot", "postgresql", "docker", "redis", "kafka", "rest api", "git", "microservices"),
                4.5, 5.5,
                "dai_hoc"
        ));

        // CV 2: React Frontend Developer
        dataset.add(new BenchmarkCv(
                "CV_02",
                "Trần Thị Bích",
                "Senior Frontend React Developer",
                """
                TRẦN THỊ BÍCH - TP. HỒ CHÍ MINH
                Email: bich.tran@example.com | Điện thoại: 0912345678
                
                TỔNG QUAN
                Chuyên viên phát triển giao diện Web với thế mạnh ReactJS, TypeScript và xây dựng UI/UX hiện đại.
                
                KINH NGHIỆM LÀM VIỆC
                03/2020 đến 12/2023: Frontend Developer - Techcom Securities
                - Phát triển giao diện sàn giao dịch chứng khoán trực tuyến bằng React, TypeScript, Redux Toolkit và Tailwind CSS.
                - Tối ưu hiệu năng Core Web Vitals, Responsive Web trên đa thiết bị.
                
                07/2018 đến 02/2020: Junior Web Developer - KMS Technology
                - Lập trình giao diện web với HTML5, CSS3, JavaScript ES6 và React.
                - Tích hợp RESTful API với backend.
                
                HỌC VẤN
                Đại học Khoa học Tự nhiên TP.HCM
                Cử nhân Khoa học Máy tính (2014 - 2018)
                
                KỸ NĂNG
                React, TypeScript, JavaScript, HTML5, CSS3, Tailwind CSS, Redux, Next.js, Git
                """,
                List.of("react", "typescript", "javascript", "tailwind css", "redux", "git"),
                5.0, 6.0,
                "dai_hoc"
        ));

        // CV 3: Fullstack Web Developer (Node/React)
        dataset.add(new BenchmarkCv(
                "CV_03",
                "Lê Hoàng Nam",
                "Fullstack Developer",
                """
                LÊ HOÀNG NAM - ĐÀ NẴNG
                Email: nam.le@example.com | Phone: 0905123456
                
                KINH NGHIỆM LÀM VIỆC
                01/2022 đến 12/2023: Fullstack Developer - Enclave Danang
                - Phát triển giải pháp SaaS quản lý doanh nghiệp với Node.js, Express, React và MongoDB.
                - Viết RESTful APIs, quản lý database PostgreSQL và deploy Docker.
                
                06/2020 đến 12/2021: Backend Developer - Savvycom
                - Xây dựng hệ thống backend API sử dụng Node.js và TypeScript.
                
                HỌC VẤN
                Đại học Bách Khoa Đà Nẵng
                Kỹ sư Kỹ thuật Phần mềm (2016 - 2020)
                
                KỸ NĂNG
                Node.js, Express, React, TypeScript, MongoDB, PostgreSQL, Docker, Git
                """,
                List.of("node.js", "react", "mongodb", "postgresql", "docker", "typescript"),
                3.2, 4.0,
                "dai_hoc"
        ));

        // CV 4: DevOps / Cloud Engineer
        dataset.add(new BenchmarkCv(
                "CV_04",
                "Phạm Quốc Cường",
                "DevOps Cloud Engineer",
                """
                PHẠM QUỐC CƯỜNG - HÀ NỘI
                
                KINH NGHIỆM LÀM VIỆC
                04/2019 đến 12/2023: Cloud & DevOps Engineer - Viettel Telecom
                - Quản lý hạ tầng đám mây AWS với Terraform và Ansible.
                - Triển khai cụm Kubernetes (EKS), container hóa ứng dụng với Docker.
                - Xây dựng hệ thống CI/CD pipeline tự động bằng Jenkins và Gitlab CI.
                
                09/2016 đến 03/2019: System Administrator - VNPT
                - Quản trị hệ điều hành Linux (CentOS, Ubuntu) và hệ thống mạng máy chủ nội bộ.
                
                HỌC VẤN
                Học viện Công nghệ Bưu chính Viễn thông
                Cử nhân Điện tử Viễn thông (2012 - 2016)
                
                KỸ NĂNG
                AWS, Docker, Kubernetes, CI/CD, Terraform, Linux, Jenkins, Ansible, Git
                """,
                List.of("aws", "docker", "kubernetes", "ci/cd", "terraform", "linux", "jenkins", "ansible"),
                7.0, 8.5,
                "dai_hoc"
        ));

        // CV 5: QA / Automation Test Engineer
        dataset.add(new BenchmarkCv(
                "CV_05",
                "Đặng Thu Trang",
                "Senior QA Automation Engineer",
                """
                ĐẶNG THU TRANG - TP. HỒ CHÍ MINH
                
                KINH NGHIỆM LÀM VIỆC
                08/2021 đến 12/2023: Senior QA Automation - Sea Group (Shopee)
                - Xây dựng test framework tự động bằng Java, Selenium WebDriver và TestNG.
                - Kiểm thử hiệu năng hệ thống chịu tải lớn bằng Apache JMeter.
                
                01/2019 đến 07/2021: QA Tester - NashTech Vietnam
                - Viết test cases, manual testing, kiểm thử API với Postman và quản lý lỗi trên Jira.
                
                HỌC VẤN
                Đại học Công nghệ Thông tin - ĐHQG TP.HCM
                Cử nhân Hệ thống Thông tin (2014 - 2018)
                
                KỸ NĂNG
                Selenium, Postman, JMeter, Java, SQL, Jira, Automation Testing, Git
                """,
                List.of("selenium", "postman", "jmeter", "java", "sql", "jira"),
                4.8, 5.5,
                "dai_hoc"
        ));

        // CV 6: Data Analyst / BI
        dataset.add(new BenchmarkCv(
                "CV_06",
                "Vũ Đức Anh",
                "Senior Data Analyst",
                """
                VŨ ĐỨC ANH - HÀ NỘI
                
                KINH NGHIỆM LÀM VIỆC
                02/2021 đến 12/2023: Data Analyst - Shopee Việt Nam
                - Xây dựng và quản trị các báo cáo kinh doanh trực quan hóa dữ liệu bằng PowerBI và Tableau.
                - Viết truy vấn SQL phức tạp phân tích cohort, phễu chuyển đổi và retention khách hàng.
                - Xử lý dữ liệu lớn bằng Python (Pandas, NumPy).
                
                06/2019 đến 01/2021: Business Analyst - VPBank
                - Phân tích yêu cầu nghiệp vụ ngân hàng số, chuẩn bị tài liệu SRS.
                
                HỌC VẤN
                Đại học Kinh tế Quốc dân
                Cử nhân Hệ thống Thông tin Quản lý (2015 - 2019)
                
                KỸ NĂNG
                Python, SQL, PowerBI, Tableau, Excel, Data Analysis, ETL
                """,
                List.of("python", "sql", "powerbi", "tableau", "excel"),
                4.4, 5.0,
                "dai_hoc"
        ));

        // CV 7: Kế toán tổng hợp
        dataset.add(new BenchmarkCv(
                "CV_07",
                "Hoàng Mai Linh",
                "Kế toán tổng hợp",
                """
                HOÀNG MAI LINH - HÀ NỘI
                
                KINH NGHIỆM LÀM VIỆC
                05/2020 đến 12/2023: Kế toán tổng hợp - Công ty CP Đầu tư Sun Group
                - Lập báo cáo tài chính năm, kiểm tra đối chiếu công nợ và sổ cái kế toán.
                - Sử dụng thành thạo phần mềm kế toán MISA và FAST.
                - Lập kế hoạch dòng tiền, làm việc với ngân hàng và kiểm toán.
                
                08/2017 đến 04/2020: Kế toán viên - Công ty TNHH Minh Khang
                - Quản lý thu chi, xuất hóa đơn chứng từ, kiểm soát chi phí trên Excel.
                
                HỌC VẤN
                Học viện Tài chính
                Cử nhân Kế toán Doanh nghiệp (2013 - 2017)
                
                KỸ NĂNG
                Kế toán tổng hợp, Báo cáo tài chính, MISA, FAST, Excel, Kế toán
                """,
                List.of("misa", "fast", "excel", "báo cáo tài chính"),
                6.0, 7.0,
                "dai_hoc"
        ));

        // CV 8: Kế toán thuế / Kiểm toán
        dataset.add(new BenchmarkCv(
                "CV_08",
                "Ngô Phương Thảo",
                "Chuyên viên Kế toán Thuế",
                """
                NGÔ PHƯƠNG THẢO - TP. HỒ CHÍ MINH
                
                KINH NGHIỆM LÀM VIỆC
                09/2020 đến 12/2023: Chuyên viên Kế toán Thuế - Vinamilk
                - Lập tờ khai thuế GTGT, TNCN, TNDN và quyết toán thuế năm theo quy định.
                - Sử dụng hệ thống ERP SAP và phần mềm MISA, Excel nâng cao.
                
                10/2017 đến 08/2020: Trợ lý Kiểm toán - Ernst & Young Vietnam (EY)
                - Tham gia đoàn kiểm toán độc lập báo cáo tài chính theo chuẩn mực kế toán VAS và IFRS.
                
                HỌC VẤN
                Đại học Kinh tế TP.HCM (UEH)
                Cử nhân Kiểm toán (2013 - 2017)
                
                KỸ NĂNG
                Kê khai thuế, Kiểm toán, Báo cáo tài chính, SAP, MISA, Excel
                """,
                List.of("kê khai thuế", "kiểm toán", "báo cáo tài chính", "sap", "misa", "excel"),
                6.0, 7.0,
                "dai_hoc"
        ));

        // CV 9: B2B Sales / Account Executive
        dataset.add(new BenchmarkCv(
                "CV_09",
                "Bùi Minh Quân",
                "Senior Account Executive B2B",
                """
                BÙI MINH QUÂN - TP. HỒ CHÍ MINH
                
                KINH NGHIỆM LÀM VIỆC
                03/2021 đến 12/2023: Senior Account Executive - Haravan
                - Tìm kiếm và đàm phán hợp đồng cung cấp giải pháp chuyển đổi số cho doanh nghiệp B2B.
                - Quản lý pipeline cơ hội bán hàng trên CRM Salesforce, đạt 130% chỉ tiêu KPI.
                
                06/2018 đến 02/2021: B2B Sales Specialist - Base.vn
                - Tư vấn giải pháp phần mềm quản trị doanh nghiệp, thuyết trình và chốt hợp đồng.
                
                HỌC VẤN
                Đại học Ngoại thương Cơ sở 2 (FTU2)
                Cử nhân Quản trị Kinh doanh Quốc tế (2014 - 2018)
                
                KỸ NĂNG
                B2B Sales, CRM, Đàm phán, Thuyết trình, Kỹ năng giao tiếp
                """,
                List.of("b2b sales", "crm", "đàm phán", "thuyết trình", "giao tiếp"),
                5.2, 6.0,
                "dai_hoc"
        ));

        // CV 10: Digital Marketing / SEO
        dataset.add(new BenchmarkCv(
                "CV_10",
                "Nguyễn Thị Hải Yến",
                "Digital Marketing Leader",
                """
                NGUYỄN THỊ HẢI YẾN - HÀ NỘI
                
                KINH NGHIỆM LÀM VIỆC
                07/2021 đến 12/2023: Digital Marketing Lead - Novaon Group
                - Hoạch định chiến dịch tiếp thị số đa kênh: Google Ads, Facebook Ads, TikTok Ads với ngân sách 500 triệu/tháng.
                - Triển khai SEO onpage, offpage đưa hàng trăm từ khóa top 1-3 Google.
                
                03/2019 đến 06/2021: Content & SEO Specialist - VCCorp
                - Sản xuất nội dung Content Marketing, phân tích lưu lượng truy cập bằng Google Analytics.
                
                HỌC VẤN
                Đại học Thương Mại
                Cử nhân Marketing (2014 - 2018)
                
                KỸ NĂNG
                SEO, Google Ads, Facebook Ads, Google Analytics, Content Marketing, SEM
                """,
                List.of("seo", "google ads", "facebook ads", "google analytics", "content marketing"),
                4.5, 5.5,
                "dai_hoc"
        ));

        // ==========================================
        // 5 EDGE CASES (Các trường hợp đặc thù biên)
        // ==========================================

        // CV 11: Edge Case 1 - Overlapping Dates (Gộp năm làm song song, không bị cộng dồn trùng lặp)
        dataset.add(new BenchmarkCv(
                "CV_11",
                "Đỗ Tuấn Kiệt",
                "Software Engineer (Overlap Test)",
                """
                ĐỖ TUẤN KIỆT - HÀ NỘI
                
                KINH NGHIỆM LÀM VIỆC
                01/2020 đến 12/2022: Java Software Engineer - Công ty Alpha (3 năm làm việc)
                06/2021 đến 06/2022: Part-time Tech Lead - Công ty Beta (1 năm song song, nằm trọn trong khoảng 2020-2022)
                01/2023 đến 12/2023: Fullstack Developer - Công ty Gamma (1 năm)
                
                HỌC VẤN
                Đại học FPT - Kỹ sư Phần mềm (2015 - 2019)
                
                KỸ NĂNG
                Java, Spring Boot, Vue.js, MySQL
                """,
                List.of("java", "spring boot", "vue", "mysql"),
                3.8, 4.2, // Tổng thời gian từ 01/2020 đến 12/2023 là 4 năm, không phải 3 + 1 + 1 = 5 năm!
                "dai_hoc"
        ));

        // CV 12: Edge Case 2 - No Education Section (Không có mục học vấn, hệ thống không crash)
        dataset.add(new BenchmarkCv(
                "CV_12",
                "Trần Văn Tự Học",
                "Freelance Developer (No Edu Test)",
                """
                TRẦN VĂN TỰ HỌC - HÀ NỘI
                Lập trình viên tự học với tinh thần tự giác cao và khả năng nghiên cứu nhanh.
                
                KINH NGHIỆM LÀM VIỆC
                01/2021 đến 12/2023: Freelance Web Developer
                - Xây dựng landing page và ứng dụng web cho khách hàng cá nhân bằng React và Node.js.
                
                KỸ NĂNG
                React, Node.js, JavaScript, HTML, CSS, Git
                """,
                List.of("react", "node.js", "javascript", "git"),
                2.8, 3.2,
                "khac" // Không có thông tin trường/bằng cấp -> "khac" an toàn
        ));

        // CV 13: Edge Case 3 - Multiple Short Skills (C, C++, C#, .NET, Go, R - không bắt nhầm ký tự)
        dataset.add(new BenchmarkCv(
                "CV_13",
                "Vũ Hải Phong",
                "Embedded & Systems Engineer (Short Skills Test)",
                """
                VŨ HẢI PHONG - ĐÀ NẴNG
                
                KINH NGHIỆM LÀM VIỆC
                01/2020 đến 12/2023: C/C++ Systems Developer - Viettel R&D
                - Thành thạo lập trình hệ thống bằng C và C++.
                - Lập trình ứng dụng Windows trên nền tảng .NET và C#.
                - Sử dụng ngôn ngữ Go để xây dựng microservices tốc độ cao.
                - Phân tích thuật toán thống kê bằng ngôn ngữ R.
                
                HỌC VẤN
                Đại học Bách Khoa Đà Nẵng - Kỹ sư Điện tử (2015 - 2019)
                
                KỸ NĂNG
                C, C++, C#, .NET, Go, R, Git
                """,
                List.of("c", "c++", "c#", ".net", "go", "r"),
                3.8, 4.2,
                "dai_hoc"
        ));

        // CV 14: Edge Case 4 - Vietnamese Month Format Variations (T3/2021 - T9/2023 & Tháng 05/2018)
        dataset.add(new BenchmarkCv(
                "CV_14",
                "Nguyễn Văn Mẫu",
                "Senior Developer (VN Month Format Test)",
                """
                NGUYỄN VĂN MẪU - HÀ NỘI
                
                KINH NGHIỆM LÀM VIỆC
                T3/2021 - T9/2023: Senior Software Engineer - CMC Global
                - Phát triển backend với Python và Django.
                
                Tháng 05/2018 đến Tháng 02/2021: Junior Programmer - Tinh Vân
                - Lập trình cơ sở dữ liệu PostgreSQL và Docker.
                
                HỌC VẤN
                Đại học Thăng Long - Cử nhân CNTT (2014 - 2018)
                
                KỸ NĂNG
                Python, Django, PostgreSQL, Docker, Git
                """,
                List.of("python", "django", "postgresql", "docker", "git"),
                5.0, 5.6, // Từ 05/2018 đến 09/2023 là khoảng 5 năm 4 tháng (5.33 năm)
                "dai_hoc"
        ));

        // CV 15: Edge Case 5 - 100% English CV
        dataset.add(new BenchmarkCv(
                "CV_15",
                "Michael John",
                "Principal Distributed Systems Architect",
                """
                MICHAEL JOHN - HO CHI MINH CITY
                Email: michael.john@example.com
                
                PROFESSIONAL SUMMARY
                Over 8 years of hands-on experience in building large-scale distributed architectures.
                
                WORK EXPERIENCE
                01/2020 - 12/2023: Lead Distributed Systems Engineer - Grab Vietnam
                - Designed high-throughput microservices handling millions of active drivers using Go, Python, and Apache Kafka.
                - Scaled database clusters on AWS and PostgreSQL with Redis caching.
                
                06/2016 - 12/2019: Software Engineer - Shopee
                - Developed backend APIs using Java, Spring Boot, and MySQL.
                
                EDUCATION
                Master of Science in Computer Science - Stanford University (2014 - 2016)
                Bachelor of Engineering - National University of Singapore (2010 - 2014)
                
                TECHNICAL SKILLS
                Go, Python, Java, Spring Boot, AWS, Kafka, PostgreSQL, Redis, Docker, Microservices, Git
                """,
                List.of("go", "python", "java", "spring boot", "aws", "kafka", "postgresql", "redis", "docker", "microservices"),
                7.2, 8.5,
                "thac_si" // Master of Science -> Thạc sĩ
        ));

        return dataset;
    }

    @Test
    @DisplayName("Độ chính xác: Trích xuất kỹ năng, kinh nghiệm, học vấn và điểm số cho 15 CV")
    void testAccuracyOn15CvDataset() {
        List<BenchmarkCv> dataset = build15CvDataset();
        assertEquals(15, dataset.size());

        int totalExpectedSkills = 0;
        int totalMatchedSkills = 0;

        for (BenchmarkCv cv : dataset) {
            RuleBasedCvAnalysisService.ParsedCvResult result =
                    analysisService.parseCvText(cv.text(), cv.candidateName());

            assertNotNull(result, "Parsed result không được null cho " + cv.id());
            assertNotNull(result.summary(), "Summary không được null cho " + cv.id());
            assertFalse(result.summary().isBlank(), "Summary không được rỗng cho " + cv.id());

            // 1. Kiểm tra điểm chất lượng trong phạm vi [0, 100]
            int qualityScore = result.scoringResult().qualityScore().intValue();
            assertTrue(qualityScore >= 0 && qualityScore <= 100,
                    "Quality score phải trong khoảng [0, 100], thực tế: " + qualityScore + " (" + cv.id() + ")");

            // 2. Kiểm tra học vấn
            assertEquals(cv.expectedEducationLevel(), result.educationLevel(),
                    "Trình độ học vấn không khớp cho " + cv.id());

            // 3. Kiểm tra số năm kinh nghiệm
            double actualYears = result.yearsExperience();
            assertTrue(actualYears >= cv.expectedMinYears() && actualYears <= cv.expectedMaxYears(),
                    String.format("%s: Số năm kinh nghiệm %.1f nằm ngoài dải mong đợi [%.1f, %.1f]",
                            cv.id(), actualYears, cv.expectedMinYears(), cv.expectedMaxYears()));

            // 4. Kiểm tra độ chính xác trích xuất kỹ năng (Recall >= 85%)
            Set<String> extractedSkillsLower = new HashSet<>();
            for (String s : result.skills()) {
                extractedSkillsLower.add(s.toLowerCase().trim());
            }

            int matchedInThisCv = 0;
            for (String expected : cv.expectedSkills()) {
                totalExpectedSkills++;
                String normalizedExpected = SkillDictionary.normalizeSkill(expected);
                if (extractedSkillsLower.contains(expected.toLowerCase().trim())
                        || (normalizedExpected != null && extractedSkillsLower.contains(normalizedExpected))) {
                    totalMatchedSkills++;
                    matchedInThisCv++;
                }
            }

            double cvSkillRecall = (double) matchedInThisCv / cv.expectedSkills().size();
            assertTrue(cvSkillRecall >= 0.85,
                    String.format("%s: Độ bao phủ kỹ năng chỉ đạt %.1f%% (kỳ vọng >= 85%%). Tìm thấy: %s, Thiếu: %s",
                            cv.id(), cvSkillRecall * 100, extractedSkillsLower, cv.expectedSkills()));

            // 5. Kiểm tra cấu trúc searchProfile JSON cho GIN index
            JsonNode searchProfile = result.parsedData().path("searchProfile");
            assertTrue(searchProfile.has("skills"), "searchProfile phải có mảng skills cho " + cv.id());
            assertTrue(searchProfile.path("skills").isArray(), "searchProfile.skills phải là array");
            assertTrue(searchProfile.path("skills").size() > 0, "searchProfile.skills không được rỗng");
            assertEquals(actualYears, searchProfile.path("yearsExperience").asDouble(), 0.01);
            assertEquals(cv.expectedEducationLevel(), searchProfile.path("educationLevel").asText());
        }

        double overallSkillAccuracy = (double) totalMatchedSkills / totalExpectedSkills * 100.0;
        System.out.printf("[BENCHMARK ACCURACY] Tổng số kỹ năng kiểm tra: %d, Khớp chính xác: %d (Độ chính xác: %.2f%%)%n",
                totalExpectedSkills, totalMatchedSkills, overallSkillAccuracy);
        assertTrue(overallSkillAccuracy >= 85.0, "Độ chính xác kỹ năng tổng thể phải >= 85%");
    }

    @Test
    @DisplayName("Hiệu năng xử lý: Tốc độ parse trung bình <= 200ms/CV (đo trên 1500 lần chạy)")
    void testPerformanceBenchmarkUnder200Ms() {
        List<BenchmarkCv> dataset = build15CvDataset();

        // 1. Warm-up JIT compiler (50 lần chạy để class loader và regex optimize)
        for (int i = 0; i < 50; i++) {
            for (BenchmarkCv cv : dataset) {
                analysisService.parseCvText(cv.text(), cv.candidateName());
            }
        }

        // 2. Đo thời gian thực tế: 100 vòng x 15 CVs = 1,500 lần phân tích
        int iterations = 100;
        List<Long> latenciesNanos = new ArrayList<>(iterations * dataset.size());

        long startBenchmarkNanos = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            for (BenchmarkCv cv : dataset) {
                long t0 = System.nanoTime();
                RuleBasedCvAnalysisService.ParsedCvResult res =
                        analysisService.parseCvText(cv.text(), cv.candidateName());
                long elapsed = System.nanoTime() - t0;
                latenciesNanos.add(elapsed);
                assertNotNull(res);
            }
        }
        long totalBenchmarkNanos = System.nanoTime() - startBenchmarkNanos;

        int totalParses = latenciesNanos.size();
        latenciesNanos.sort(Long::compare);

        double totalMs = totalBenchmarkNanos / 1_000_000.0;
        double avgMsPerCv = totalMs / totalParses;
        double minMs = latenciesNanos.get(0) / 1_000_000.0;
        double maxMs = latenciesNanos.get(latenciesNanos.size() - 1) / 1_000_000.0;
        double p50Ms = latenciesNanos.get((int) (totalParses * 0.50)) / 1_000_000.0;
        double p95Ms = latenciesNanos.get((int) (totalParses * 0.95)) / 1_000_000.0;
        double p99Ms = latenciesNanos.get((int) (totalParses * 0.99)) / 1_000_000.0;

        System.out.println("===============================================================");
        System.out.println("          BÁO CÁO BENCHMARK ENGINE PHÂN TÍCH CV (RULE-BASED)    ");
        System.out.println("===============================================================");
        System.out.printf("  Tổng số CV kiểm tra:           %d CVs (10 Dev + 5 Edge Cases)%n", dataset.size());
        System.out.printf("  Số lần thực thi đo đạc:        %d lượt%n", totalParses);
        System.out.printf("  Tổng thời gian benchmark:      %.2f ms%n", totalMs);
        System.out.printf("  Thời gian trung bình / 1 CV:   %.3f ms (Tiêu chuẩn: <= 200 ms)%n", avgMsPerCv);
        System.out.printf("  Tốc độ xử lý (Throughput):     %.0f CV/giây%n", (totalParses / (totalMs / 1000.0)));
        System.out.printf("  Phân vị Min:                   %.3f ms%n", minMs);
        System.out.printf("  Phân vị P50 (Median):          %.3f ms%n", p50Ms);
        System.out.printf("  Phân vị P95:                   %.3f ms%n", p95Ms);
        System.out.printf("  Phân vị P99:                   %.3f ms%n", p99Ms);
        System.out.printf("  Phân vị Max:                   %.3f ms%n", maxMs);
        System.out.println("===============================================================");

        // Tiêu chuẩn nghiệm thu: trung bình <= 200ms
        assertTrue(avgMsPerCv <= 200.0,
                String.format("Thời gian trung bình %.3f ms vượt quá ngưỡng 200 ms", avgMsPerCv));
    }
}
