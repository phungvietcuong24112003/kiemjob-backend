package com.kiemjob.backend.service.cvparser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RuleBasedScoringEngine and SummaryGenerator Tests")
class ScoringAndSummaryTest {

    @Test
    @DisplayName("Chấm điểm CV đầy đủ: Điểm >= 75 và có suggestions chi tiết")
    void testEvaluateCvQuality() {
        String cvText = """
                Nguyễn Văn A - Email: nguyenvana@gmail.com - SĐT: 0912345678
                Địa chỉ: Hà Nội
                
                MỤC TIÊU NGHỀ NGHIỆP:
                Trở thành chuyên viên phát triển Backend cao cấp, đóng góp vào việc xây dựng và phát triển các hệ thống chịu tải lớn, mang lại giá trị cao cho người dùng và tổ chức.
                
                KINH NGHIỆM LÀM VIỆC:
                Công ty Cổ phần Công nghệ ABC (01/2021 - 12/2023)
                Vị trí: Backend Developer
                - Tham gia phát triển hệ thống xử lý giao dịch tài chính cốt lõi phục vụ hơn 500k người dùng hoạt động mỗi ngày.
                - Thiết kế kiến trúc microservices và triển khai các API RESTful sử dụng Java và Spring Boot.
                - Tối ưu hóa truy vấn cơ sở dữ liệu PostgreSQL và cấu hình cơ chế bộ nhớ đệm Redis giúp giảm 30% thời gian phản hồi của API.
                - Xây dựng 5 microservices xử lý thanh toán với độ sẵn sàng cao 99.9%, đảm bảo tính toàn vẹn dữ liệu tài chính.
                - Thiết lập quy trình tích hợp và phân phối liên tục (CI/CD) sử dụng Docker, Git và Jenkins, tự động hóa quy trình kiểm thử và triển khai ứng dụng.
                - Phối hợp chặt chẽ với đội ngũ frontend, QA và sản phẩm theo mô hình Agile/Scrum để hoàn thành đúng tiến độ các sprint.
                
                DỰ ÁN NỔI BẬT:
                Hệ thống Quản lý Bán lẻ Đa kênh:
                - Phụ trách module thanh toán và tích hợp cổng thanh toán VNPay, MoMo, ZaloPay.
                - Xử lý tải cao trong các đợt khuyến mãi lớn, hệ thống không xảy ra downtime.
                
                KỸ NĂNG:
                Java, Spring Boot, PostgreSQL, Redis, Docker, Git, CI/CD, Microservices
                
                HỌC VẤN:
                Cử nhân Công nghệ Thông tin, Đại học Bách Khoa Hà Nội (2016 - 2020)
                Tốt nghiệp loại Giỏi, GPA: 3.5/4.0
                """;

        RuleBasedScoringEngine.ScoringResult result = RuleBasedScoringEngine.evaluateCv(
                cvText,
                "Nguyễn Văn A",
                List.of("java", "spring boot", "postgresql", "redis", "docker", "git", "ci/cd", "microservices"),
                3.0,
                "dai_hoc"
        );

        assertThat(result.qualityScore().intValue()).isGreaterThanOrEqualTo(75);
        assertThat(result.skillScore()).isEqualTo(25);
        assertThat(result.experienceScore()).isEqualTo(30); // Có số liệu 500k, 30%, 99.9%
        assertThat(result.educationScore()).isEqualTo(15);  // Đại học
        assertThat(result.formatScore()).isEqualTo(15);     // Độ dài vừa vặn
    }

    @Test
    @DisplayName("Sinh tóm tắt CV chính xác theo template, không bịa thông tin")
    void testSummaryGeneration() {
        String summary = SummaryGenerator.generateSummary(
                "Nguyễn Văn A",
                List.of("backend developer"),
                3.0,
                "middle",
                List.of("java", "spring boot", "postgresql"),
                "dai_hoc",
                "Công nghệ thông tin",
                "Hà Nội"
        );

        assertThat(summary).contains("Backend Developer");
        assertThat(summary).contains("3 năm kinh nghiệm");
        assertThat(summary).contains("Công nghệ thông tin");
        assertThat(summary).contains("Java, Spring Boot, PostgreSQL");
        assertThat(summary).contains("Đại học");
        assertThat(summary).contains("Hà Nội");
    }

    @Test
    @DisplayName("P1-7 & P1-11: Không tính '2 months' là số liệu định lượng; tên phải có trong CV; Summary bỏ câu thiếu dữ liệu")
    void testScoringAndSummaryEdgeCases() {
        String cvNoMetricsNoName = "Email: test@gmail.com SĐT: 0912345678\nKinh nghiệm: 2 months làm việc.";
        RuleBasedScoringEngine.ScoringResult res = RuleBasedScoringEngine.evaluateCv(
                cvNoMetricsNoName,
                "Trần Văn B",
                List.of("java"),
                0.2,
                "khac"
        );
        // Không cộng 10đ số liệu định lượng (chỉ có 10đ exp), không cộng 5đ họ tên (vì không có Trần Văn B trong CV)
        assertThat(res.experienceScore()).isEqualTo(10);

        String emptySummary = SummaryGenerator.generateSummary(
                "A", List.of(""), 0.0, "intern", List.of(), "khac", "Tổng hợp", null
        );
        assertThat(emptySummary).doesNotContain("Khác");
        assertThat(emptySummary).doesNotContain("Đang cập nhật");
        assertThat(emptySummary).doesNotContain("Tổng hợp");
        assertThat(emptySummary).doesNotContain("Chuyên viên chuyên môn");
    }
}
