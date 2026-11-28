package com.kiemjob.backend.service.cvparser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("WeightedMatchingService Tests")
class WeightedMatchingServiceTest {

    @Test
    @DisplayName("Chuẩn hóa trọng số động khi recruiter chỉ chọn Kỹ năng và Kinh nghiệm")
    void testDynamicWeightNormalization() {
        // Recruiter chỉ lọc: 2 kỹ năng (Java, Spring Boot) + tối thiểu 2 năm kinh nghiệm
        // Trọng số: Skill (40%) + Exp (30%) = 70%. Chuẩn hóa về 100%.
        WeightedMatchingService.MatchResult result = WeightedMatchingService.calculateMatch(
                List.of("java", "spring boot"),
                2.0,
                null, // không lọc chức danh
                null, // không lọc học vấn
                null, // không lọc địa điểm
                List.of("java", "spring boot", "postgresql"),
                3.0,
                List.of("backend developer"),
                "Java Developer",
                "dai_hoc",
                "Hà Nội",
                BigDecimal.valueOf(85)
        );

        // Khớp 2/2 kỹ năng (1.0 * 0.4) + Đạt 3 năm >= 2 năm (1.0 * 0.3) = 0.7 / 0.7 * 100 = 100%
        assertThat(result.matchScore()).isEqualTo(100);
        assertThat(result.matchedSkills()).containsExactlyInAnyOrder("java", "spring boot");
        assertThat(result.reason()).contains("Khớp 2/2 kỹ năng yêu cầu");
        assertThat(result.reason()).contains("Kinh nghiệm 3.0 năm đáp ứng yêu cầu tối thiểu (2.0 năm)");
    }

    @Test
    @DisplayName("Vượt quá số năm kinh nghiệm yêu cầu chỉ đạt tối đa điểm thành phần (không được thưởng vượt trần)")
    void testExceedingExperienceNoBonus() {
        // Yêu cầu: 1 năm. Ứng viên: 10 năm kinh nghiệm.
        WeightedMatchingService.MatchResult result = WeightedMatchingService.calculateMatch(
                List.of("java"),
                1.0,
                null,
                null,
                null,
                List.of("java"),
                10.0,
                List.of("backend developer"),
                "Java Developer",
                "dai_hoc",
                "Hà Nội",
                BigDecimal.valueOf(80)
        );

        // Điểm vẫn là 100, không được vượt quá 100
        assertThat(result.matchScore()).isEqualTo(100);
    }

    @Test
    @DisplayName("Không chọn tiêu chí lọc nào -> matchScore trả về chính qualityScore của CV")
    void testNoFilterSelectedFallbackToQualityScore() {
        WeightedMatchingService.MatchResult result = WeightedMatchingService.calculateMatch(
                List.of(),
                null,
                null,
                null,
                null,
                List.of("java"),
                2.0,
                List.of("developer"),
                null,
                "dai_hoc",
                "Hà Nội",
                BigDecimal.valueOf(78)
        );

        assertThat(result.matchScore()).isEqualTo(78);
        assertThat(result.reason()).contains("điểm chất lượng");
    }
}
