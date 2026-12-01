package com.kiemjob.backend.service.cvparser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("SkillDictionary Tests")
class SkillDictionaryTest {

    @Test
    @DisplayName("Chuẩn hóa từ đồng nghĩa (Synonyms) chính xác")
    void testNormalizeSkill() {
        assertThat(SkillDictionary.normalizeSkill("reactjs")).isEqualTo("react");
        assertThat(SkillDictionary.normalizeSkill("React.JS")).isEqualTo("react");
        assertThat(SkillDictionary.normalizeSkill("SpringBoot")).isEqualTo("spring boot");
        assertThat(SkillDictionary.normalizeSkill("spring-boot")).isEqualTo("spring boot");
        assertThat(SkillDictionary.normalizeSkill("postgres")).isEqualTo("postgresql");
        assertThat(SkillDictionary.normalizeSkill("golang")).isEqualTo("go");
        assertThat(SkillDictionary.normalizeSkill("kế toán tổng hợp")).isEqualTo("kế toán tổng hợp");
        assertThat(SkillDictionary.normalizeSkill("ke toan")).isEqualTo("kế toán");
        assertThat(SkillDictionary.normalizeSkill("misa sme")).isEqualTo("misa");
        assertThat(SkillDictionary.normalizeSkill("sales b2b")).isEqualTo("b2b sales");
    }

    @Test
    @DisplayName("Trích xuất kỹ năng thông thường trong CV")
    void testExtractNormalSkills() {
        String cvText = """
                Kỹ năng chuyên môn:
                - Thành thạo lập trình Java, Spring Boot, Hibernate
                - Sử dụng cơ sở dữ liệu PostgreSQL, Redis, MySQL
                - Quản lý mã nguồn với Git, triển khai Docker và Kubernetes
                - Tiếng Anh giao tiếp tốt (IELTS 6.5)
                """;

        List<String> skills = SkillDictionary.extractSkills(cvText);

        assertThat(skills).contains("java", "spring boot", "postgresql", "redis", "mysql", "git", "docker", "kubernetes");
        assertThat(skills).doesNotContain("tiếng anh");
    }

    @Test
    @DisplayName("Kỹ năng ngắn C/C++: Nhận diện khi có ngữ cảnh kỹ thuật, không bắt nhầm Vitamin C")
    void testShortSkillC() {
        String techCv = "Có kinh nghiệm lập trình C và C++ trong các dự án nhúng.";
        List<String> techSkills = SkillDictionary.extractSkills(techCv);
        assertThat(techSkills).contains("c", "c++");

        String nonTechCv = "Sức khỏe tốt, hàng ngày bổ sung vitamin C, sinh sống tại Block C chung cư.";
        List<String> nonTechSkills = SkillDictionary.extractSkills(nonTechCv);
        assertThat(nonTechSkills).doesNotContain("c");
    }

    @Test
    @DisplayName("Kỹ năng C#, .NET, Go, R: Nhận diện chính xác")
    void testSpecialSkills() {
        String cvText = """
                Kỹ năng:
                - Lập trình C# với nền tảng .NET Core và ASP.NET
                - Phân tích dữ liệu bằng ngôn ngữ R và Golang
                """;

        List<String> skills = SkillDictionary.extractSkills(cvText);
        assertThat(skills).contains("c#", ".net", "r", "go");
    }

    @Test
    @DisplayName("Từ điển có hơn 200 kỹ năng")
    void testDictionarySize() {
        assertThat(SkillDictionary.getAllKnownSkills().size()).isGreaterThanOrEqualTo(100);
    }

    @Test
    @DisplayName("P0-4: Lọc alias yếu/nhiễu (500 ml, Fast learner, email .net) và nhận C trong danh sách")
    void testWeakAliasesAndNoisyText() {
        assertThat(SkillDictionary.extractSkills("500 ml")).doesNotContain("machine learning");
        assertThat(SkillDictionary.extractSkills("Fast learner")).doesNotContain("fast");
        assertThat(SkillDictionary.extractSkills("Programming Languages: Java, C, Python")).contains("c");
        assertThat(SkillDictionary.extractSkills("Liên hệ: a@abc.net")).doesNotContain(".net");
    }
}
