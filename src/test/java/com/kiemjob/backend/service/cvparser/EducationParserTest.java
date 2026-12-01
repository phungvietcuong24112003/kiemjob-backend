package com.kiemjob.backend.service.cvparser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("EducationParser Tests")
class EducationParserTest {

    @Test
    @DisplayName("Nhận diện bằng Đại học / Cử nhân trong mục Học vấn")
    void testUniversityDegree() {
        String cvText = """
                HỌC VẤN:
                - Tốt nghiệp Cử nhân ngành Công nghệ Thông tin, Đại học Bách Khoa Hà Nội (2018 - 2022)
                - Điểm GPA: 3.4/4.0
                """;

        String level = EducationParser.parseEducation(cvText);
        assertThat(level).isEqualTo("dai_hoc");
    }

    @Test
    @DisplayName("Nhận diện Thạc sĩ và Tiến sĩ")
    void testMasterAndDoctorate() {
        String masterCv = "Trình độ học vấn: Thạc sĩ Quản trị Kinh doanh (MBA), Đại học Quốc gia.";
        assertThat(EducationParser.parseEducation(masterCv)).isEqualTo("thac_si");

        String docCv = "Học vấn: Tiến sĩ Khoa học Máy tính (Ph.D in Computer Science).";
        assertThat(EducationParser.parseEducation(docCv)).isEqualTo("tien_si");
    }

    @Test
    @DisplayName("Tránh nhận nhầm chức danh 'Software Engineer' trong kinh nghiệm thành bằng đại học")
    void testSoftwareEngineerNotMistakenAsDegree() {
        String cvText = """
                KINH NGHIỆM LÀM VIỆC:
                Công ty ABC: Đảm nhiệm vai trò Software Engineer từ 2020 đến nay.
                
                HỌC VẤN:
                Tốt nghiệp Cao đẳng FPT Polytechnic (2017 - 2020).
                """;

        String level = EducationParser.parseEducation(cvText);
        // Trình độ phải là cao đẳng từ mục học vấn, không bị chữ "Engineer" trong mục kinh nghiệm lừa
        assertThat(level).isEqualTo("cao_dang");
    }

    @Test
    @DisplayName("Không có thông tin học vấn rõ ràng -> trả về 'khac'")
    void testUnknownEducation() {
        String cvText = "Tôi là lập trình viên tự học, có đam mê với công nghệ web.";
        String level = EducationParser.parseEducation(cvText);
        assertThat(level).isEqualTo("khac");
    }

    @Test
    @DisplayName("P0-3: Không bắt nhầm MS Office, Ba Đình, Scrum Master; nhận dạng Học viện, Cao học, tiêu đề === HỌC VẤN ===")
    void testFalsePositivesAndSectionHeaders() {
        assertThat(EducationParser.parseEducation("Đại học Bách Khoa\nKỹ năng: MS Office, Java")).isEqualTo("dai_hoc");
        assertThat(EducationParser.parseEducation("Địa chỉ: Ba Đình, Hà Nội")).isNotEqualTo("dai_hoc");
        assertThat(EducationParser.parseEducation("Chứng chỉ Scrum Master")).isNotEqualTo("thac_si");
        assertThat(EducationParser.parseEducation("=== HỌC VẤN ===\nHọc viện Công nghệ Bưu chính Viễn thông")).isEqualTo("dai_hoc");
        assertThat(EducationParser.parseEducation("Học vấn (Education): Cao học Kinh tế")).isEqualTo("thac_si");
    }
}
