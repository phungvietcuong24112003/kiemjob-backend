package com.kiemjob.backend.service.cvparser;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.ai.util.PdfTextExtractor;
import com.kiemjob.backend.dto.cv.CvAnalysisResponse;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("RuleBasedCvAnalysisService Unit Tests")
class RuleBasedCvAnalysisServiceTest {

    @Mock
    private CvRepository cvRepository;
    @Mock
    private CvPdfFileRepository cvPdfFileRepository;
    @Mock
    private CvAnalysisRepository cvAnalysisRepository;
    @Mock
    private PdfTextExtractor pdfTextExtractor;
    @Mock
    private org.springframework.beans.factory.ObjectProvider<S3Client> s3ClientProvider;
    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private CvCareerObjectiveRepository cvCareerObjectiveRepository;
    @Mock
    private CvSkillGroupRepository cvSkillGroupRepository;
    @Mock
    private CvWorkExperienceRepository cvWorkExperienceRepository;
    @Mock
    private CvEducationRepository cvEducationRepository;
    @Mock
    private CvProjectRepository cvProjectRepository;
    @Mock
    private CvCertificateRepository cvCertificateRepository;
    @Mock
    private CvAwardRepository cvAwardRepository;
    @Mock
    private CvHobbyRepository cvHobbyRepository;
    @Mock
    private CvMoreRepository cvMoreRepository;
    @Mock
    private CandidateLinkRepository candidateLinkRepository;

    private ObjectMapper objectMapper = new ObjectMapper();
    private RuleBasedCvAnalysisService service;

    private Candidate candidate;
    private Cv cv;
    private CvPdfFile pdfFile;
    private Path tempUploadDir;
    private Path tempPdfFile;

    @BeforeEach
    void setUp() throws IOException {
        tempUploadDir = Files.createTempDirectory("test-uploads");
        tempPdfFile = Files.createFile(tempUploadDir.resolve("sample.pdf"));
        Files.write(tempPdfFile, "%PDF-1.4 test sample".getBytes());

        service = new RuleBasedCvAnalysisService(
                cvRepository,
                cvPdfFileRepository,
                cvAnalysisRepository,
                pdfTextExtractor,
                s3ClientProvider,
                objectMapper,
                transactionManager,
                cvCareerObjectiveRepository,
                cvSkillGroupRepository,
                cvWorkExperienceRepository,
                cvEducationRepository,
                cvProjectRepository,
                cvCertificateRepository,
                cvAwardRepository,
                cvHobbyRepository,
                cvMoreRepository,
                candidateLinkRepository
        );
        ReflectionTestUtils.setField(service, "uploadDir", tempUploadDir.toString());

        candidate = new Candidate();
        ReflectionTestUtils.setField(candidate, "id", 1L);
        candidate.setFullname("Nguyễn Văn A");

        cv = Cv.builder()
                .id(10L)
                .candidate(candidate)
                .title("CV Backend Developer")
                .isPublic(false)
                .build();

        pdfFile = CvPdfFile.builder()
                .id(100L)
                .cvId(10L)
                .fileName("cv.pdf")
                .bucketName("local")
                .objectKey("sample.pdf")
                .fileSizeBytes(2048L)
                .versionNo(1)
                .isCurrent(true)
                .build();

        // TransactionManager execute callback mock
        lenient().when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    }

    @Test
    @DisplayName("Phân tích CV từ PDF thành công: cập nhật is_public=true, reset CV khác, sinh v2-rule-based")
    void testAnalyzeAndPublish_PdfSuccess() {
        String sampleCvText = """
                Nguyễn Văn A - Email: nguyenvana@gmail.com - SĐT: 0912345678
                Địa chỉ: Hà Nội
                
                KINH NGHIỆM LÀM VIỆC:
                Công ty Cổ phần Công nghệ ABC (01/2020 - 12/2023)
                Vị trí: Backend Developer
                - Xây dựng hệ thống tài chính phục vụ 500k người dùng mỗi ngày.
                - Tối ưu hóa truy vấn PostgreSQL và Redis giảm 30% thời gian phản hồi.
                
                KỸ NĂNG:
                Java, Spring Boot, PostgreSQL, Redis, Docker, Git, CI/CD
                
                HỌC VẤN:
                Cử nhân Công nghệ Thông tin, Đại học Bách Khoa Hà Nội (2016 - 2020)
                """;

        when(cvRepository.findWithCandidateByIdAndCandidateId(10L, 1L)).thenReturn(Optional.of(cv));
        when(cvPdfFileRepository.findByCvIdAndIsCurrentTrue(10L)).thenReturn(Optional.of(pdfFile));
        when(pdfTextExtractor.extractText(any(), eq(false))).thenReturn(sampleCvText);
        when(cvRepository.findWithCandidateById(10L)).thenReturn(Optional.of(cv));
        when(cvAnalysisRepository.findByCv_Id(10L)).thenReturn(Optional.empty());

        when(cvAnalysisRepository.save(any(CvAnalysis.class))).thenAnswer(invocation -> {
            CvAnalysis a = invocation.getArgument(0);
            ReflectionTestUtils.setField(a, "id", 50L);
            return a;
        });

        CvAnalysisResponse response = service.analyzeAndPublish(1L, 10L);

        assertThat(response).isNotNull();
        assertThat(response.getAnalysisStatus()).isEqualTo("completed");

        verify(cvRepository).resetOtherPublicCvs(1L, 10L);
        assertThat(cv.getIsPublic()).isTrue();

        ArgumentCaptor<CvAnalysis> analysisCaptor = ArgumentCaptor.forClass(CvAnalysis.class);
        verify(cvAnalysisRepository).save(analysisCaptor.capture());
        CvAnalysis saved = analysisCaptor.getValue();

        assertThat(saved.getPromptVersion()).isEqualTo(RuleBasedCvAnalysisService.PARSER_VERSION);
        assertThat(saved.getContentHash()).isNotBlank();
        assertThat(saved.getParsedData().path("searchProfile").path("skills").isArray()).isTrue();
        assertThat(saved.getParsedData().path("searchProfile").path("skills").toString()).contains("java");
        assertThat(saved.getParsedData().path("searchProfile").path("skills").toString()).contains("spring boot");
    }

    @Test
    @DisplayName("Ném CvParsingException NO_PDF khi không có file PDF và không có nội dung DB")
    void testAnalyzeAndPublish_ThrowsNoPdfWhenMissing() {
        when(cvRepository.findWithCandidateByIdAndCandidateId(10L, 1L)).thenReturn(Optional.of(cv));
        when(cvPdfFileRepository.findByCvIdAndIsCurrentTrue(10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.analyzeAndPublish(1L, 10L))
                .isInstanceOf(CvParsingException.class)
                .satisfies(e -> {
                    CvParsingException cpe = (CvParsingException) e;
                    assertThat(cpe.getErrorCode()).isEqualTo(CvParsingException.ErrorCode.NO_PDF);
                });
    }

    @Test
    @DisplayName("Ném CvParsingException NO_TEXT khi text PDF quá ngắn (< 50 ký tự)")
    void testAnalyzeAndPublish_ThrowsNoTextWhenTooShort() {
        when(cvRepository.findWithCandidateByIdAndCandidateId(10L, 1L)).thenReturn(Optional.of(cv));
        when(cvPdfFileRepository.findByCvIdAndIsCurrentTrue(10L)).thenReturn(Optional.of(pdfFile));
        when(pdfTextExtractor.extractText(any(), eq(false))).thenReturn("Quá ngắn");

        assertThatThrownBy(() -> service.analyzeAndPublish(1L, 10L))
                .isInstanceOf(CvParsingException.class)
                .satisfies(e -> {
                    CvParsingException cpe = (CvParsingException) e;
                    assertThat(cpe.getErrorCode()).isEqualTo(CvParsingException.ErrorCode.NO_TEXT);
                });
    }

    @Test
    @DisplayName("Ném CvParsingException ENCRYPTED khi PDF bị khóa quyền trích xuất")
    void testAnalyzeAndPublish_ThrowsEncryptedWhenLocked() {
        when(cvRepository.findWithCandidateByIdAndCandidateId(10L, 1L)).thenReturn(Optional.of(cv));
        when(cvPdfFileRepository.findByCvIdAndIsCurrentTrue(10L)).thenReturn(Optional.of(pdfFile));
        when(pdfTextExtractor.extractText(any(), eq(false))).thenThrow(
                new CvParsingException(CvParsingException.ErrorCode.ENCRYPTED)
        );

        assertThatThrownBy(() -> service.analyzeAndPublish(1L, 10L))
                .isInstanceOf(CvParsingException.class)
                .satisfies(e -> {
                    CvParsingException cpe = (CvParsingException) e;
                    assertThat(cpe.getErrorCode()).isEqualTo(CvParsingException.ErrorCode.ENCRYPTED);
                });
    }

    @Test
    @DisplayName("Idempotency: Bỏ qua parse lại nếu đã có kết quả v2-rule-based với cùng contentHash")
    void testAnalyzeAndPublish_IdempotentWhenAlreadyAnalyzed() {
        String sampleCvText = "Nguyễn Văn A - Backend Developer với kỹ năng Java, Spring Boot, PostgreSQL tại Hà Nội. Kinh nghiệm 3 năm.";
        when(cvRepository.findWithCandidateByIdAndCandidateId(10L, 1L)).thenReturn(Optional.of(cv));
        when(cvPdfFileRepository.findByCvIdAndIsCurrentTrue(10L)).thenReturn(Optional.of(pdfFile));
        when(pdfTextExtractor.extractText(any(), eq(false))).thenReturn(sampleCvText);

        // Giả lập đã có CvAnalysis v3-rule-based với cùng hash (gồm PARSER_VERSION + tên + cvText)
        CvAnalysis existing = CvAnalysis.builder()
                .id(99L)
                .cv(cv)
                .analysisStatus("completed")
                .promptVersion(RuleBasedCvAnalysisService.PARSER_VERSION)
                .build();

        String realHash = RuleBasedCvAnalysisService.sha256Hex(
                RuleBasedCvAnalysisService.PARSER_VERSION + "|Nguyễn Văn A|" + sampleCvText
        );
        existing.setContentHash(realHash);

        when(cvAnalysisRepository.findByCv_Id(10L)).thenReturn(Optional.of(existing));
        when(cvRepository.findWithCandidateById(10L)).thenReturn(Optional.of(cv));

        CvAnalysisResponse response = service.analyzeAndPublish(1L, 10L);

        assertThat(response).isNotNull();
        assertThat(response.getId()).isEqualTo(99L);
        // Không gọi save mới trên CvAnalysis vì đã có kết quả hợp lệ
        verify(cvAnalysisRepository, never()).save(any(CvAnalysis.class));
        verify(cvRepository).resetOtherPublicCvs(1L, 10L);
    }

    @Test
    @DisplayName("P1-6: CV tạo trên web tính yearsExperience & educationLevel từ dữ liệu có cấu trúc, không in chữ 'null'")
    void testWebCreatedCvStructuredDataAndNoNullString() {
        when(cvRepository.findWithCandidateByIdAndCandidateId(10L, 1L)).thenReturn(Optional.of(cv));
        when(cvPdfFileRepository.findByCvIdAndIsCurrentTrue(10L)).thenReturn(Optional.empty());

        CvWorkExperience exp = CvWorkExperience.builder()
                .cv(cv)
                .companyName("Công ty Công nghệ XYZ")
                .position(null) // cố tình null để kiểm tra safe()
                .startDate(java.time.LocalDate.of(2021, 1, 1))
                .endDate(java.time.LocalDate.of(2022, 12, 31))
                .isCurrent(false)
                .description("Phát triển hệ thống Java, Spring Boot, PostgreSQL và Docker cho doanh nghiệp.")
                .build();
        CvEducation edu = CvEducation.builder()
                .cv(cv)
                .schoolName("Đại học Bách Khoa Hà Nội")
                .startDate(java.time.LocalDate.of(2016, 9, 1))
                .endDate(java.time.LocalDate.of(2020, 6, 1))
                .rank("Giỏi")
                .build();

        when(cvWorkExperienceRepository.findByCv_IdOrderByStartDateDesc(10L)).thenReturn(java.util.List.of(exp));
        when(cvEducationRepository.findByCv_IdOrderByStartDateDesc(10L)).thenReturn(java.util.List.of(edu));

        String builtText = service.buildCvTextFromDatabase(10L, cv);
        assertThat(builtText).doesNotContain("null");
        assertThat(builtText).contains("01/2021 - 12/2022");

        when(cvRepository.findWithCandidateById(10L)).thenReturn(Optional.of(cv));
        when(cvAnalysisRepository.findByCv_Id(10L)).thenReturn(Optional.empty());
        when(cvAnalysisRepository.save(any(CvAnalysis.class))).thenAnswer(inv -> {
            CvAnalysis a = inv.getArgument(0);
            ReflectionTestUtils.setField(a, "id", 88L);
            return a;
        });

        CvAnalysisResponse res = service.analyzeAndPublish(1L, 10L);
        assertThat(res.getParsedData().path("searchProfile").path("yearsExperience").asDouble()).isEqualTo(2.0);
        assertThat(res.getParsedData().path("searchProfile").path("educationLevel").asText()).isEqualTo("dai_hoc");
    }

    @Test
    @DisplayName("P2-13: Chặn Path Traversal khi đọc file PDF cục bộ")
    void testPathTraversalBlocked() {
        CvPdfFile traversalPdf = CvPdfFile.builder()
                .id(101L)
                .cvId(10L)
                .bucketName("local")
                .objectKey("../../etc/passwd")
                .isCurrent(true)
                .build();

        when(cvRepository.findWithCandidateByIdAndCandidateId(10L, 1L)).thenReturn(Optional.of(cv));
        when(cvPdfFileRepository.findByCvIdAndIsCurrentTrue(10L)).thenReturn(Optional.of(traversalPdf));

        assertThatThrownBy(() -> service.analyzeAndPublish(1L, 10L))
                .isInstanceOf(CvParsingException.class)
                .satisfies(e -> assertThat(((CvParsingException) e).getErrorCode())
                        .isEqualTo(CvParsingException.ErrorCode.NO_PDF));
    }
}
