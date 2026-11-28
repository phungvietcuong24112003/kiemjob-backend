package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.ai.cvcheck.PythonCvAnalyzeResponse;
import com.kiemjob.backend.dto.cv.CvAnalysisRequest;
import com.kiemjob.backend.dto.cv.CvAnalysisResponse;
import com.kiemjob.backend.dto.cv.CvScoreRequest;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.ai.PythonCvCheckClient;
import com.kiemjob.backend.service.ai.cache.ApplicationAiScoreCache;
import com.kiemjob.backend.service.cvparser.RuleBasedCvAnalysisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CvAnalysisServiceTest {

    @Mock
    private CvAnalysisRepository analysisRepository;
    @Mock
    private CvRepository cvRepository;
    @Mock
    private ApplicationRepository applicationRepository;
    @Mock
    private JobSkillRepository jobSkillRepository;
    @Mock
    private JobPostSpecializationRepository jobPostSpecializationRepository;
    @Mock
    private ApplicationAiScoreCache aiScoreCache;
    @Mock
    private CurrentUserService currentUserService;
    @Mock
    private CvOwnershipService cvOwnershipService;
    @Mock
    private RuleBasedCvAnalysisService ruleBasedCvAnalysisService;
    @Mock
    private PythonCvCheckClient pythonCvCheckClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private CvAnalysisService cvAnalysisService;

    private static final Long CV_ID = 1L;
    private static final Long CANDIDATE_ID = 10L;

    private Cv sampleCv;
    private CvAnalysis sampleAnalysis;

    @BeforeEach
    void setUp() {
        cvAnalysisService = new CvAnalysisService(
                analysisRepository,
                cvRepository,
                applicationRepository,
                jobSkillRepository,
                jobPostSpecializationRepository,
                aiScoreCache,
                currentUserService,
                cvOwnershipService,
                ruleBasedCvAnalysisService,
                pythonCvCheckClient,
                objectMapper
        );

        sampleCv = new Cv();
        sampleCv.setId(CV_ID);
        sampleCv.setTitle("Backend Developer CV");

        sampleAnalysis = CvAnalysis.builder()
                .id(100L)
                .cv(sampleCv)
                .qualityScore(BigDecimal.valueOf(85))
                .summary("Bản tóm tắt chuyên môn")
                .analysisStatus("completed")
                .analyzedAt(LocalDateTime.now())
                .build();
    }

    @Test
    @DisplayName("scoreCv gọi Python AI Service để chấm điểm CV thành công")
    void shouldScoreCvWithPythonAiServiceSuccessfully() {
        String cvText = "NGUYỄN VĂN AN - Lập trình viên Java Backend với 3 năm kinh nghiệm làm việc với Spring Boot và PostgreSQL.";
        when(cvRepository.findByIdAndCandidate_Id(CV_ID, CANDIDATE_ID)).thenReturn(Optional.of(sampleCv));
        when(ruleBasedCvAnalysisService.extractCvText(CV_ID, sampleCv)).thenReturn(cvText);
        when(analysisRepository.findByCv_Id(CV_ID)).thenReturn(Optional.empty());

        PythonCvAnalyzeResponse mockAiRes = PythonCvAnalyzeResponse.builder()
                .success(true)
                .qualityScore(85.5)
                .summary("Ứng viên có kỹ năng tốt về Spring Boot và cơ sở dữ liệu.")
                .strengths(List.of("Thông tin liên hệ đầy đủ", "Kinh nghiệm làm việc có mốc thời gian rõ ràng"))
                .weaknesses(List.of("Chưa có chứng chỉ chuyên môn bổ trợ"))
                .suggestions(List.of("Bổ sung chứng chỉ AWS", "Thêm số liệu kết quả định lượng"))
                .skills(List.of("java", "spring boot", "postgresql"))
                .language("vi")
                .algorithmVersion("v1")
                .build();

        when(pythonCvCheckClient.analyzeCv(cvText)).thenReturn(mockAiRes);
        when(analysisRepository.save(any(CvAnalysis.class))).thenAnswer(invocation -> {
            CvAnalysis a = invocation.getArgument(0);
            a.setId(100L);
            return a;
        });

        CvAnalysisResponse result = cvAnalysisService.scoreCv(CANDIDATE_ID, CV_ID, new CvScoreRequest());

        assertThat(result).isNotNull();
        assertThat(result.getQualityScore()).isEqualByComparingTo("85.50");
        assertThat(result.getSummary()).isEqualTo("Ứng viên có kỹ năng tốt về Spring Boot và cơ sở dữ liệu.");
        assertThat(result.getStrengths()).contains("Thông tin liên hệ đầy đủ");
        assertThat(result.getWeaknesses()).contains("Chưa có chứng chỉ chuyên môn bổ trợ");
        assertThat(result.getSuggestions()).contains("Bổ sung chứng chỉ AWS");
        assertThat(result.getPromptVersion()).isEqualTo("v1-python-rule-based");

        verify(cvOwnershipService).checkCvWriteAccess(CV_ID, CANDIDATE_ID);
        verify(pythonCvCheckClient).analyzeCv(cvText);
        verify(analysisRepository).save(any(CvAnalysis.class));
    }

    @Test
    @DisplayName("scoreCv trả về bản ghi cached nếu cùng contentHash và version v1-python-rule-based")
    void shouldReturnCachedAnalysisWhenContentHashMatches() {
        String cvText = "CV mẫu với nội dung đầy đủ trên 50 ký tự để trích xuất văn bản.";
        String hash = RuleBasedCvAnalysisService.sha256Hex(cvText);

        CvAnalysis cached = CvAnalysis.builder()
                .id(200L)
                .cv(sampleCv)
                .qualityScore(BigDecimal.valueOf(90))
                .summary("Bản ghi đã lưu trong bộ đệm")
                .analysisStatus("completed")
                .contentHash(hash)
                .promptVersion("v1-python-rule-based")
                .build();

        when(cvRepository.findByIdAndCandidate_Id(CV_ID, CANDIDATE_ID)).thenReturn(Optional.of(sampleCv));
        when(ruleBasedCvAnalysisService.extractCvText(CV_ID, sampleCv)).thenReturn(cvText);
        when(analysisRepository.findByCv_Id(CV_ID)).thenReturn(Optional.of(cached));

        CvAnalysisResponse result = cvAnalysisService.scoreCv(CANDIDATE_ID, CV_ID, new CvScoreRequest());

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(200L);
        assertThat(result.getQualityScore()).isEqualByComparingTo("90");
        verify(pythonCvCheckClient, never()).analyzeCv(anyString());
        verify(analysisRepository, never()).save(any(CvAnalysis.class));
    }

    @Test
    @DisplayName("scoreCv ném ngoại lệ 503 và lưu status failed khi Python Service lỗi")
    void shouldHandlePythonServiceFailureAndSaveFailedStatus() {
        String cvText = "CV mẫu với nội dung đầy đủ trên 50 ký tự để trích xuất văn bản.";
        when(cvRepository.findByIdAndCandidate_Id(CV_ID, CANDIDATE_ID)).thenReturn(Optional.of(sampleCv));
        when(ruleBasedCvAnalysisService.extractCvText(CV_ID, sampleCv)).thenReturn(cvText);
        when(analysisRepository.findByCv_Id(CV_ID)).thenReturn(Optional.empty());
        when(pythonCvCheckClient.analyzeCv(cvText)).thenThrow(new RuntimeException("Connection refused to AI Service"));

        assertThatThrownBy(() -> cvAnalysisService.scoreCv(CANDIDATE_ID, CV_ID, new CvScoreRequest()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Dịch vụ AI chấm điểm CV tạm thời không phản hồi");

        verify(analysisRepository).save(argThat(a -> "failed".equals(a.getAnalysisStatus()) && a.getLastError() != null));
    }

    @Test
    @DisplayName("create lưu mới bản ghi cv_analysis")
    void shouldCreateCvAnalysisSuccessfully() {
        when(cvRepository.findByIdAndCandidate_Id(CV_ID, CANDIDATE_ID)).thenReturn(Optional.of(sampleCv));
        when(analysisRepository.findByCv_Id(CV_ID)).thenReturn(Optional.empty());
        when(analysisRepository.save(any(CvAnalysis.class))).thenReturn(sampleAnalysis);

        CvAnalysisRequest req = new CvAnalysisRequest();
        req.setQualityScore(BigDecimal.valueOf(85));
        req.setSummary("Bản tóm tắt chuyên môn");
        req.setAnalysisStatus("completed");

        CvAnalysisResponse response = cvAnalysisService.create(CANDIDATE_ID, CV_ID, req);

        assertThat(response).isNotNull();
        assertThat(response.getId()).isEqualTo(100L);
        verify(analysisRepository).save(any(CvAnalysis.class));
    }

    @Test
    @DisplayName("getByCvId trả về phân tích nếu tồn tại")
    void shouldReturnAnalysisByCvId() {
        when(cvRepository.findByIdAndCandidate_Id(CV_ID, CANDIDATE_ID)).thenReturn(Optional.of(sampleCv));
        when(analysisRepository.findByCv_Id(CV_ID)).thenReturn(Optional.of(sampleAnalysis));

        Optional<CvAnalysisResponse> res = cvAnalysisService.getByCvId(CANDIDATE_ID, CV_ID);

        assertThat(res).isPresent();
        assertThat(res.get().getId()).isEqualTo(100L);
    }

    @Test
    @DisplayName("delete xóa bản ghi phân tích CV")
    void shouldDeleteAnalysisSuccessfully() {
        when(cvRepository.findByIdAndCandidate_Id(CV_ID, CANDIDATE_ID)).thenReturn(Optional.of(sampleCv));
        when(analysisRepository.findByIdAndCv_Id(100L, CV_ID)).thenReturn(Optional.of(sampleAnalysis));

        cvAnalysisService.delete(CANDIDATE_ID, CV_ID, 100L);

        verify(analysisRepository).delete(sampleAnalysis);
    }
}
