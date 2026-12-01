package com.kiemjob.backend.service.cvparser;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.ai.util.PdfTextExtractor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("CV Parser Regression Tests (5 Synthetic CVs + PDF Contact Score)")
class CvParserRegressionTest {

    @Test
    @DisplayName("Regression 1: CV IT Backend với PDF thật có email/SĐT đạt đủ 15đ liên hệ")
    void testItCvFromPdfPreservesContactScore() throws IOException {
        String cvContent = """
                Nguyen Van Minh
                Backend Developer - Ha Noi
                Email: minh.dev@example.com
                Phone: 0912345678
                Experience: 01/2021 - 12/2023
                Skills: Java, Spring Boot, PostgreSQL, Redis, Docker, Kubernetes, Git, CI/CD
                Education: Bachelor of Software Engineering
                """;

        byte[] pdfBytes;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                cs.newLineAtOffset(40, 720);
                for (String line : cvContent.split("\n")) {
                    cs.showText(line.trim());
                    cs.newLineAtOffset(0, -16);
                }
                cs.endText();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            pdfBytes = baos.toByteArray();
        }

        PdfTextExtractor extractor = new PdfTextExtractor();
        String extracted = extractor.extractText(pdfBytes, false);

        List<String> skills = SkillDictionary.extractSkills(extracted);
        ExperienceParser.ExperienceResult exp = ExperienceParser.parseExperience(extracted);
        String edu = EducationParser.parseEducation(extracted);
        List<String> titles = JobTitleParser.extractJobTitles(extracted);
        String industry = ProfileMetadataParser.detectIndustry(skills, titles, extracted);
        String location = ProfileMetadataParser.extractLocation(extracted);
        RuleBasedScoringEngine.ScoringResult score = RuleBasedScoringEngine.evaluateCv(
                extracted, "Nguyen Van Minh", skills, exp.yearsExperience(), edu
        );

        assertThat(industry).isEqualTo("Công nghệ thông tin");
        assertThat(location).isEqualTo("Hà Nội");
        assertThat(exp.yearsExperience()).isEqualTo(3.0);
        assertThat(edu).isEqualTo("dai_hoc");
        assertThat(score.suggestions()).doesNotContain("Email");
        assertThat(score.suggestions()).doesNotContain("số điện thoại");
    }

    @Test
    @DisplayName("Regression 2: CV Kế toán (không nhầm 'tài chính' thành senior)")
    void testAccountingCv() {
        String cvText = """
                Trần Thị Lan
                Địa chỉ: Hải Phòng
                Email: lan.kt@example.com - SĐT: 0988111222
                Vị trí: Kế toán tổng hợp
                KINH NGHIỆM LÀM VIỆC:
                Công ty Thương mại Sao Mai (03/2021 - 02/2024)
                - Lập báo cáo tài chính, kê khai thuế định kỳ bằng phần mềm MISA và FAST.
                KỸ NĂNG:
                Kế toán tổng hợp, Báo cáo tài chính, Báo cáo thuế, MISA, FAST, Excel
                HỌC VẤN:
                Cử nhân Kế toán, Học viện Tài chính (2016 - 2020)
                """;

        List<String> skills = SkillDictionary.extractSkills(cvText);
        ExperienceParser.ExperienceResult exp = ExperienceParser.parseExperience(cvText);
        String edu = EducationParser.parseEducation(cvText);
        List<String> titles = JobTitleParser.extractJobTitles(cvText);
        String seniority = JobTitleParser.parseSeniorityFromExperience(cvText, exp);
        String industry = ProfileMetadataParser.detectIndustry(skills, titles, cvText);
        String location = ProfileMetadataParser.extractLocation(cvText);

        assertThat(industry).isEqualTo("Tài chính - Kế toán");
        assertThat(location).isEqualTo("Hải Phòng");
        assertThat(edu).isEqualTo("dai_hoc");
        assertThat(skills).contains("kế toán tổng hợp", "misa", "fast").doesNotContain("kế toán");
        assertThat(seniority).isEqualTo("middle");
    }

    @Test
    @DisplayName("Regression 3: CV Sales / Marketing")
    void testSalesMarketingCv() {
        String cvText = """
                Lê Hoàng Nam
                Address: Da Nang
                Digital Marketing Executive & B2B Sales Executive
                KINH NGHIỆM:
                Công ty Truyền thông ABC (01/2022 - 12/2024)
                - Chạy chiến dịch Google Ads, Facebook Ads, SEO tăng 35% lượt truy cập.
                - Quản lý CRM và phát triển thị trường doanh thu đạt 2 tỷ/quý.
                KỸ NĂNG:
                Digital Marketing, SEO, Google Ads, Facebook Ads, CRM, B2B Sales
                """;

        List<String> skills = SkillDictionary.extractSkills(cvText);
        ExperienceParser.ExperienceResult exp = ExperienceParser.parseExperience(cvText);
        List<String> titles = JobTitleParser.extractJobTitles(cvText);
        String industry = ProfileMetadataParser.detectIndustry(skills, titles, cvText);
        String location = ProfileMetadataParser.extractLocation(cvText);
        RuleBasedScoringEngine.ScoringResult score = RuleBasedScoringEngine.evaluateCv(
                cvText, "Lê Hoàng Nam", skills, exp.yearsExperience(), "khac"
        );

        assertThat(location).isEqualTo("Đà Nẵng");
        assertThat(exp.yearsExperience()).isEqualTo(3.0);
        assertThat(industry).isIn("Marketing", "Kinh doanh - Bán hàng");
        assertThat(score.experienceScore()).isEqualTo(30); // Có 35%, 2 tỷ
    }

    @Test
    @DisplayName("Regression 4: CV Fresher chỉ có Học vấn (không tính năm học thành kinh nghiệm)")
    void testFresherEducationOnlyCv() {
        String cvText = """
                Phạm Minh Tuấn
                Địa chỉ: Cần Thơ
                Fresher Backend Developer
                HỌC VẤN:
                Đại học Cần Thơ (2020 - 2024)
                KỸ NĂNG:
                Java, SQL, Git, MS Office
                """;

        ExperienceParser.ExperienceResult exp = ExperienceParser.parseExperience(cvText);
        String edu = EducationParser.parseEducation(cvText);
        String seniority = JobTitleParser.parseSeniorityFromExperience(cvText, exp);

        assertThat(exp.yearsExperience()).isEqualTo(0.0);
        assertThat(exp.found()).isFalse();
        assertThat(edu).isEqualTo("dai_hoc");
        assertThat(seniority).isEqualTo("fresher");
    }

    @Test
    @DisplayName("Regression 5: CV tổng hợp từ DB dạng === ... ===")
    void testDbFormattedCv() {
        String cvText = """
                Tiêu đề CV: Java Backend Developer

                === MỤC TIÊU NGHỀ NGHIỆP ===
                Mong muốn phát triển hệ thống backend hiệu năng cao.

                === KỸ NĂNG ===
                - Ngôn ngữ: Java, SQL, C
                - Framework & Tools: Spring Boot, PostgreSQL, Redis, Docker, Git

                === KINH NGHIỆM LÀM VIỆC ===
                - Công ty: TechViet | Vị trí: Backend Developer (01/2021 - 12/2022)
                  Mô tả: Xây dựng REST API và tối ưu truy vấn giảm 25% thời gian phản hồi.

                === HỌC VẤN ===
                - Trường: Học viện Công nghệ Bưu chính Viễn thông (09/2016 - 06/2020)
                  Xếp loại: Khá
                """;

        List<String> skills = SkillDictionary.extractSkills(cvText);
        ExperienceParser.ExperienceResult exp = ExperienceParser.parseExperience(cvText);
        String edu = EducationParser.parseEducation(cvText);
        List<String> titles = JobTitleParser.extractJobTitles(cvText);
        String industry = ProfileMetadataParser.detectIndustry(skills, titles, cvText);

        assertThat(skills).contains("java", "c", "spring boot", "postgresql", "redis", "docker", "git");
        assertThat(exp.yearsExperience()).isEqualTo(2.0);
        assertThat(edu).isEqualTo("dai_hoc");
        assertThat(industry).isEqualTo("Công nghệ thông tin");
    }
}
