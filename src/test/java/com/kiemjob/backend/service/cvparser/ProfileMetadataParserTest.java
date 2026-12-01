package com.kiemjob.backend.service.cvparser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ProfileMetadataParser Tests")
class ProfileMetadataParserTest {

    @Test
    @DisplayName("P1-9: Ngành nghề cần >= 2 từ khóa khác nhau và hỗ trợ nhận diện từ toàn văn")
    void testDetectIndustryWithFullTextAndThreshold() {
        assertThat(ProfileMetadataParser.detectIndustry(List.of("fast"), List.of(), "Fast learner"))
                .isEqualTo("Tổng hợp");

        assertThat(ProfileMetadataParser.detectIndustry(
                List.of(),
                List.of(),
                "Điều dưỡng, bệnh viện Bạch Mai, chăm sóc bệnh nhân"
        )).isEqualTo("Y tế - Dược");
    }

    @Test
    @DisplayName("P1-9: Trích xuất địa điểm ưu tiên nhãn Địa chỉ, không nhầm tên người (Nguyễn Long An), hỗ trợ không dấu")
    void testExtractLocationPriorityAndSafety() {
        assertThat(ProfileMetadataParser.extractLocation("Địa chỉ: Nam Định\nTừng làm việc tại Hà Nội"))
                .isEqualTo("Nam Định");

        assertThat(ProfileMetadataParser.extractLocation("Nguyễn Long An\nEmail: longan@gmail.com\nKỹ năng: Java"))
                .isNull();

        assertThat(ProfileMetadataParser.extractLocation("Address: Da Nang, Viet Nam"))
                .isEqualTo("Đà Nẵng");
    }
}
