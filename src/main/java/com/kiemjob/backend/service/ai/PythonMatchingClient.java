package com.kiemjob.backend.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.ai.matching.PythonMatchRequest;
import com.kiemjob.backend.dto.ai.matching.PythonMatchResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
@Service
public class PythonMatchingClient {

    private final RestClient aiMatchingRestClient;
    private final ObjectMapper objectMapper;

    public PythonMatchingClient(
            @Qualifier("aiMatchingRestClient") RestClient aiMatchingRestClient,
            ObjectMapper objectMapper
    ) {
        this.aiMatchingRestClient = aiMatchingRestClient;
        this.objectMapper = objectMapper;
    }

    public PythonMatchResponse matchCvAndJob(PythonMatchRequest request) {
        Long cvId = request.getCv() != null ? request.getCv().getCvId() : null;
        Long jobId = request.getJob() != null ? request.getJob().getJobId() : null;
        int cvLen = (request.getCv() != null && request.getCv().getRawText() != null)
                ? request.getCv().getRawText().length() : 0;

        try {
            log.info("Gửi yêu cầu AI CV-Job Matching sang Python Service: cvId={}, jobId={}, cvLen={}",
                    cvId, jobId, cvLen);

            String rawJson = aiMatchingRestClient.post()
                    .uri("/api/v1/match")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IllegalStateException("Phản hồi rỗng từ dịch vụ Python CV-Job Matching");
            }

            return objectMapper.readValue(rawJson, PythonMatchResponse.class);
        } catch (RestClientResponseException ex) {
            log.error("Python Matching Service trả lỗi HTTP {}: {}",
                    ex.getStatusCode().value(), ex.getResponseBodyAsString());
            throw new IllegalStateException("Lỗi gọi Python Matching Service: HTTP " + ex.getStatusCode().value(), ex);
        } catch (Exception ex) {
            log.error("Không thể kết nối Python Matching Service cho cvId={}, jobId={}: {}",
                    cvId, jobId, ex.getMessage());
            throw new IllegalStateException("Dịch vụ phân tích CV-Job tạm thời không khả dụng: " + ex.getMessage(), ex);
        }
    }
}
