package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.cvsearch.CvSearchRequest;
import com.kiemjob.backend.dto.cvsearch.CvSearchResponse;
import com.kiemjob.backend.dto.cvsearch.CvSearchResponse.CvSearchResult;
import com.kiemjob.backend.dto.cvsearch.CvSearchResponse.SearchFilters;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("CvSearchService Tests (Rule-based & Weighted Matching)")
class CvSearchServiceTest {

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private CvSearchService cvSearchService;

    @Mock
    private Query nativeQuery;

    @BeforeEach
    void setUp() {
        lenient().when(entityManager.createNativeQuery(anyString())).thenReturn(nativeQuery);
    }

    @Test
    @DisplayName("parseQuery: Phân tích câu hỏi tự nhiên thành SearchFilters chính xác bằng Regex & Dictionaries")
    void testParseQuery_NaturalLanguage() {
        String query = "Cần tìm Backend Developer có ít nhất 3 năm kinh nghiệm tại Hà Nội thành thạo Java, Spring Boot";
        SearchFilters filters = cvSearchService.parseQuery(query);

        assertThat(filters).isNotNull();
        assertThat(filters.getSkills()).contains("java", "spring boot");
        assertThat(filters.getTitles()).contains("backend developer");
        assertThat(filters.getMinYears()).isEqualTo(3.0);
        assertThat(filters.getLocation()).isEqualTo("Hà Nội");
        assertThat(filters.getIndustry()).isEqualTo("Công nghệ thông tin");
    }

    @Test
    @DisplayName("search: Xếp hạng ứng viên bằng WeightedMatchingService chính xác theo độ khớp")
    void testSearch_WeightedMatchingRanking() {
        // Mock dữ liệu 2 ứng viên trả về từ DB
        String cand1Json = """
                {
                    "searchProfile": {
                        "skills": ["java", "spring boot", "postgresql"],
                        "yearsExperience": 3.0,
                        "educationLevel": "dai_hoc",
                        "location": "Hà Nội",
                        "jobTitles": ["backend developer"]
                    }
                }
                """;
        Object[] row1 = new Object[] {
                10L, 100L, "Nguyễn Văn A", "Senior Backend Developer", "avatar1.png",
                "Hà Nội", cand1Json, "Tóm tắt ứng viên 1", new BigDecimal("85.0")
        };

        String cand2Json = """
                {
                    "searchProfile": {
                        "skills": ["python", "django"],
                        "yearsExperience": 1.0,
                        "educationLevel": "cao_dang",
                        "location": "Hồ Chí Minh",
                        "jobTitles": ["python developer"]
                    }
                }
                """;
        Object[] row2 = new Object[] {
                20L, 200L, "Trần Văn B", "Junior Python Developer", "avatar2.png",
                "Hồ Chí Minh", cand2Json, "Tóm tắt ứng viên 2", new BigDecimal("70.0")
        };

        when(nativeQuery.getResultList()).thenReturn(List.of(row1, row2));

        CvSearchRequest request = CvSearchRequest.builder()
                .jobTitle("Backend Developer")
                .skills(List.of("java", "spring boot"))
                .minYears(2.0)
                .location("Hà Nội")
                .page(0)
                .size(10)
                .build();

        CvSearchResponse response = cvSearchService.search(request);

        assertThat(response).isNotNull();
        assertThat(response.getTotalFound()).isEqualTo(2);
        assertThat(response.getResults()).hasSize(2);

        CvSearchResult topResult = response.getResults().get(0);
        assertThat(topResult.getCvId()).isEqualTo(10L);
        assertThat(topResult.getFullName()).isEqualTo("Nguyễn Văn A");
        assertThat(topResult.getMatchScore()).isGreaterThanOrEqualTo(85);
        assertThat(topResult.getMatchedSkills()).contains("java", "spring boot");
        assertThat(topResult.getReason()).contains("Khớp");

        CvSearchResult secondResult = response.getResults().get(1);
        assertThat(secondResult.getCvId()).isEqualTo(20L);
        assertThat(secondResult.getMatchScore()).isLessThan(topResult.getMatchScore());
    }

    @Test
    @DisplayName("search: Trả về danh sách rỗng khi không tìm thấy ứng viên trong DB")
    void testSearch_EmptyCandidates() {
        when(nativeQuery.getResultList()).thenReturn(List.of());

        CvSearchRequest request = CvSearchRequest.builder()
                .skills(List.of("ruby on rails"))
                .minYears(10.0)
                .build();

        CvSearchResponse response = cvSearchService.search(request);

        assertThat(response).isNotNull();
        assertThat(response.getTotalFound()).isEqualTo(0);
        assertThat(response.getResults()).isEmpty();
    }

    @Test
    @DisplayName("search: Tìm theo ngành Công nghệ thông tin trả về CV Developer dù searchProfile.industry bị null")
    void testSearch_ByIndustry_PhungVietCuongMissingIndustryInProfile() {
        String cuongJson = """
                {
                    "searchProfile": {
                        "skills": ["css", "express", "html", "java", "mysql"],
                        "yearsExperience": 4.0,
                        "educationLevel": "dai_hoc",
                        "jobTitles": ["developer"]
                    }
                }
                """;
        String cuongSummary = "Phùng Việt Cường là Developer với khoảng 4.0 năm kinh nghiệm thực tế. "
                + "Có năng lực chuyên môn tập trung vào: css, express, html, java, mysql. Học vấn đạt trình độ Đại học.";
        Object[] cuongRow = new Object[] {
                30L, 300L, "Phùng Việt Cường", "Developer", null,
                "Hà Nội", cuongJson, cuongSummary, new BigDecimal("82.0")
        };

        String keToanJson = """
                {
                    "searchProfile": {
                        "skills": ["misa", "kế toán tổng hợp"],
                        "yearsExperience": 3.0,
                        "educationLevel": "dai_hoc",
                        "jobTitles": ["kế toán tổng hợp"]
                    }
                }
                """;
        Object[] keToanRow = new Object[] {
                31L, 301L, "Nguyễn Thị C", "Kế toán tổng hợp", null,
                "Hà Nội", keToanJson, "Kế toán tổng hợp 3 năm kinh nghiệm MISA, báo cáo tài chính.", new BigDecimal("80.0")
        };

        when(nativeQuery.getResultList()).thenReturn(List.of(cuongRow, keToanRow));

        CvSearchRequest request = CvSearchRequest.builder()
                .industry("Công nghệ thông tin")
                .page(0)
                .size(10)
                .build();

        CvSearchResponse response = cvSearchService.search(request);

        assertThat(response).isNotNull();
        assertThat(response.getTotalFound()).isEqualTo(1);
        assertThat(response.getResults()).hasSize(1);
        assertThat(response.getResults().get(0).getFullName()).isEqualTo("Phùng Việt Cường");
        assertThat(response.getResults().get(0).getMatchScore()).isGreaterThanOrEqualTo(35);
    }
}
