package com.kiemjob.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.ai.AiLabelResult;
import com.kiemjob.backend.dto.ai.AiModerationResponse;
import com.kiemjob.backend.service.AiModerationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AiModerationServiceTest {

    private RestClient.Builder restClientBuilder;
    private MockRestServiceServer mockServer;
    private ObjectMapper objectMapper;
    private AiModerationService moderationService;

    private static final String VALID_AI_RESPONSE = """
            {
              "title": "Tuyển dụng nhân viên online",
              "results": {
                "UPFRONT_FEE_REQUEST": { "prediction": 0, "probability": 0.3011 },
                "JOB_SCAM": { "prediction": 0, "probability": 0.3611 },
                "PYRAMID_INVEST": { "prediction": 0, "probability": 0.2030 },
                "TOXIC_CONTENT": { "prediction": 0, "probability": 0.2883 },
                "DISCRIMINATION": { "prediction": 0, "probability": 0.2591 },
                "SPAM_ADS": { "prediction": 1, "probability": 0.6089 }
              }
            }
            """;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        restClientBuilder = RestClient.builder().baseUrl("https://kiemjob-ai-moderation.onrender.com");
        mockServer = MockRestServiceServer.bindTo(restClientBuilder).build();
        RestClient restClient = restClientBuilder.build();

        moderationService = new AiModerationService(restClient, objectMapper);
    }

    @Test
    @DisplayName("1. Phản hồi JSON hợp lệ với 6 nhãn -> Parse thành công")
    void testModerate_ValidResponse_Success() {
        mockServer.expect(requestTo("https://kiemjob-ai-moderation.onrender.com/predict"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE))
                .andRespond(withSuccess(VALID_AI_RESPONSE, MediaType.APPLICATION_JSON));

        AiModerationResponse response = moderationService.moderate("Tuyển dụng nhân viên online", "Chi tiết bài đăng");

        mockServer.verify();
        assertNotNull(response);
        assertEquals("Tuyển dụng nhân viên online", response.title());
        assertNotNull(response.results());
        assertEquals(6, response.results().size());

        AiLabelResult spamAds = response.results().get("SPAM_ADS");
        assertNotNull(spamAds);
        assertEquals(1, spamAds.prediction());
        assertEquals(0.6089, spamAds.probability(), 0.0001);

        AiLabelResult fee = response.results().get("UPFRONT_FEE_REQUEST");
        assertNotNull(fee);
        assertEquals(0, fee.prediction());
        assertEquals(0.3011, fee.probability(), 0.0001);
    }

    @Test
    @DisplayName("2. AI Service trả về mã lỗi HTTP 500 -> Bắt lỗi và ném RuntimeException")
    void testModerate_Http500_ThrowsException() {
        mockServer.expect(requestTo("https://kiemjob-ai-moderation.onrender.com/predict"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"Internal Server Error\"}"));

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                moderationService.moderate("Tuyển dụng", "Nội dung bài đăng")
        );

        mockServer.verify();
        assertTrue(ex.getMessage().contains("500") || ex.getMessage().contains("AI Moderation"));
    }

    @Test
    @DisplayName("3. Kết nối mạng timeout -> Ném RuntimeException")
    void testModerate_Timeout_ThrowsException() {
        mockServer.expect(requestTo("https://kiemjob-ai-moderation.onrender.com/predict"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(request -> {
                    throw new ResourceAccessException("Connection timed out");
                });

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                moderationService.moderate("Tuyển dụng", "Nội dung bài đăng")
        );

        mockServer.verify();
        assertTrue(ex.getMessage().contains("timed out") || ex.getMessage().contains("AI Moderation"));
    }

    @Test
    @DisplayName("4. Phản hồi thiếu trường results -> Ném RuntimeException")
    void testModerate_MissingResults_ThrowsException() {
        String invalidJson = "{\"title\": \"Tin tuyển dụng\", \"data\": {}}";

        mockServer.expect(requestTo("https://kiemjob-ai-moderation.onrender.com/predict"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(invalidJson, MediaType.APPLICATION_JSON));

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                moderationService.moderate("Tuyển dụng", "Nội dung bài đăng")
        );

        mockServer.verify();
        assertTrue(ex.getMessage().contains("results"));
    }
}
