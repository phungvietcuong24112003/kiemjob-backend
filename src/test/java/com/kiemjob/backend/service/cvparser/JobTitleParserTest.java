package com.kiemjob.backend.service.cvparser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("JobTitleParser Tests")
class JobTitleParserTest {

    @Test
    @DisplayName("Trích xuất chức danh công việc phổ biến")
    void testExtractJobTitles() {
        String text = "Ứng viên có định hướng trở thành Backend Developer hoặc DevOps Engineer.";
        List<String> titles = JobTitleParser.extractJobTitles(text);

        assertThat(titles).contains("backend developer", "devops engineer");
    }

    @Test
    @DisplayName("Phát hiện cấp bậc: Không bị nhầm chữ 'chính sách' thành cấp bậc 'chính' (Senior)")
    void testSeniorityNotMistakenByPolicy() {
        String policyText = "Luôn tuân thủ chính sách công ty và quy trình phát triển phần mềm.";
        String seniority = JobTitleParser.parseSeniority(policyText, 1.0);

        // Chữ 'chính sách' KHÔNG được tính là 'senior'
        assertThat(seniority).isNotEqualTo("senior");
    }

    @Test
    @DisplayName("Nhận diện chính xác cấp bậc Senior khi có từ khóa chuẩn")
    void testSeniorRecognition() {
        String seniorText = "Chuyên viên chính phụ trách kiến trúc hệ thống.";
        String seniority = JobTitleParser.parseSeniority(seniorText, 4.0);

        assertThat(seniority).isEqualTo("senior");
    }

    @Test
    @DisplayName("So khớp chức danh tương đương: Java Developer khớp Backend Developer với mức 0.7")
    void testEquivalentTitleScore() {
        double score = JobTitleParser.calculateTitleMatchScore(
                "Backend Developer",
                List.of("java developer"),
                "Java Backend Engineer"
        );

        assertThat(score).isGreaterThanOrEqualTo(0.7);
    }
}
