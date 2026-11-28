package com.kiemjob.backend.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.config.ai.AiCvCheckConfig;
import com.kiemjob.backend.config.ai.AiCvCheckProperties;
import com.kiemjob.backend.dto.ai.cvcheck.PythonCvAnalyzeResponse;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

@Disabled("Chỉ chạy thủ công khi cần kiểm tra kết nối trực tiếp tới Render")
class PythonCvCheckClientLiveTest {

    @Test
    @DisplayName("Test gọi thực tế tới Render Service https://kiemjob-ai-check-cv.onrender.com")
    void testLiveRenderCall() {
        AiCvCheckProperties props = new AiCvCheckProperties();
        props.setBaseUrl("https://kiemjob-ai-check-cv.onrender.com");
        props.setTimeout(30000);

        AiCvCheckConfig config = new AiCvCheckConfig();
        RestClient restClient = config.aiCvCheckRestClient(props);
        ObjectMapper mapper = new ObjectMapper();

        PythonCvCheckClient client = new PythonCvCheckClient(restClient, mapper);

        String sampleText = "NGUYỄN VĂN AN - Java Spring Boot Developer, 3 năm kinh nghiệm với PostgreSQL, Docker, Git. Tốt nghiệp Đại học Bách Khoa Hà Nội.";
        PythonCvAnalyzeResponse response = client.analyzeCv(sampleText);

        System.out.println("Quality Score: " + response.getQualityScore());
        System.out.println("Summary: " + response.getSummary());
        System.out.println("ParsedData: " + response.getParsedData());

        assertThat(response).isNotNull();
        assertThat(response.getQualityScore()).isNotNull();
        assertThat(response.getParsedData()).isNotNull();
        assertThat(response.getParsedData().has("scoring")).isTrue();
    }
}
