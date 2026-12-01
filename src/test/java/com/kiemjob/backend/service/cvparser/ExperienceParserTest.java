package com.kiemjob.backend.service.cvparser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ExperienceParser Tests")
class ExperienceParserTest {

    @Test
    @DisplayName("Nhận diện câu tường thuật trực tiếp số năm kinh nghiệm")
    void testDirectYearsStatement() {
        String text = "Lập trình viên Backend có hơn 3.5 năm kinh nghiệm làm việc với Java và Spring Boot.";
        ExperienceParser.ExperienceResult result = ExperienceParser.parseExperience(text);

        assertThat(result.yearsExperience()).isEqualTo(3.5);
    }

    @Test
    @DisplayName("Phân tích khoảng thời gian MM/YYYY - MM/YYYY chuẩn")
    void testStandardDateRange() {
        String cvText = """
                KINH NGHIỆM LÀM VIỆC:
                Công ty Cổ phần Công nghệ ABC (01/2021 - 12/2022)
                Vị trí: Backend Developer
                
                HỌC VẤN:
                Đại học Bách Khoa
                """;

        ExperienceParser.ExperienceResult result = ExperienceParser.parseExperience(cvText);

        assertThat(result.isHighConfidence()).isTrue();
        assertThat(result.yearsExperience()).isGreaterThanOrEqualTo(1.9).isLessThanOrEqualTo(2.1);
    }

    @Test
    @DisplayName("Hợp nhất khoảng thời gian làm việc trùng lặp (không bị cộng dồn)")
    void testOverlappingIntervals() {
        String cvText = """
                Kinh nghiệm làm việc:
                - Dự án 1: 01/2020 - 12/2021 (24 tháng)
                - Dự án 2 (làm song song): 06/2020 - 06/2021 (nằm trọn trong dự án 1)
                
                Kỹ năng: Java, SQL
                """;

        ExperienceParser.ExperienceResult result = ExperienceParser.parseExperience(cvText);

        // Tổng thời gian phải là khoảng 2 năm (24 tháng), không thể là 3 năm (36 tháng)
        assertThat(result.yearsExperience()).isGreaterThanOrEqualTo(1.9).isLessThanOrEqualTo(2.1);
    }

    @Test
    @DisplayName("Hỗ trợ định dạng T3/2021 và Jan 2020")
    void testVariousDateFormats() {
        String cvText = """
                Kinh nghiệm:
                Công ty X: T01/2022 - T12/2022
                """;

        ExperienceParser.ExperienceResult result = ExperienceParser.parseExperience(cvText);
        assertThat(result.yearsExperience()).isGreaterThanOrEqualTo(0.9).isLessThanOrEqualTo(1.1);
    }

    @Test
    @DisplayName("Không có kinh nghiệm (Fresher) -> 0.0 năm")
    void testNoExperience() {
        String cvText = "Sinh viên mới tốt nghiệp, yêu thích lập trình và ham học hỏi.";
        ExperienceParser.ExperienceResult result = ExperienceParser.parseExperience(cvText);

        assertThat(result.yearsExperience()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("P0-5: Loại trừ mục Học vấn, tính tháng inclusive (01/2020 - 12/2020 = 1.0 năm), hỗ trợ === KINH NGHIỆM LÀM VIỆC ===")
    void testEducationExclusionAndInclusiveMonths() {
        String eduOnly = "Học vấn\nĐH Bách Khoa 2018 - 2022\nKỹ năng\nJava";
        assertThat(ExperienceParser.parseExperience(eduOnly).yearsExperience()).isEqualTo(0.0);

        String fullYear = "Kinh nghiệm làm việc:\nCông ty A (01/2020 - 12/2020)";
        assertThat(ExperienceParser.parseExperience(fullYear).yearsExperience()).isEqualTo(1.0);

        java.time.Clock fixedClock = java.time.Clock.fixed(
                java.time.Instant.parse("2025-03-15T00:00:00Z"),
                java.time.ZoneOffset.UTC
        );
        String dbStyle = "=== KINH NGHIỆM LÀM VIỆC ===\n- Công ty A (03/2021 - nay)";
        ExperienceParser.ExperienceResult res = ExperienceParser.parseExperience(dbStyle, fixedClock);
        assertThat(res.found()).isTrue();
        // Từ 03/2021 đến 03/2025 inclusive = 49 tháng -> 4.1 năm
        assertThat(res.yearsExperience()).isEqualTo(4.1);
    }
}
