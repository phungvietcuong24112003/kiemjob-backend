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

    @Test
    @DisplayName("P0-2: Không bắt nhầm 'tài chính', 'quản lý thời gian', và trả 'unknown' khi không có dữ liệu thời gian")
    void testSeniorityFalsePositivesAndUnknown() {
        assertThat(JobTitleParser.parseSeniority("Kế toán tài chính, 1 năm", 1.0)).isNotEqualTo("senior");
        assertThat(JobTitleParser.parseSeniority("Kỹ năng quản lý thời gian", 1.0)).isNotEqualTo("manager");
        assertThat(JobTitleParser.parseSeniority("Ứng viên IT", null)).isEqualTo("unknown");
        assertThat(JobTitleParser.parseSeniority("Trưởng phòng kinh doanh", 0.5)).isEqualTo("unknown");
    }

    @Test
    @DisplayName("P1-10: Bỏ qua chuỗi rỗng khi tính TitleMatchScore và trích xuất thêm chức danh mới")
    void testTitleMatchBlankAndNewTitles() {
        assertThat(JobTitleParser.calculateTitleMatchScore("java developer", List.of(""), null)).isEqualTo(0.0);
        assertThat(JobTitleParser.extractJobTitles("Ứng tuyển vị trí Java Developer hoặc Kế toán viên"))
                .contains("java developer", "kế toán viên");
    }
}
