package com.kiemjob.backend.service.cvparser;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kiemjob.backend.ai.util.PdfTextExtractor;
import com.kiemjob.backend.dto.cv.CvAnalysisResponse;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Service phân tích CV Rule-based độc lập trong Java Spring Boot.
 *
 * NGUYÊN TẮC KIẾN TRÚC:
 * 1. Đọc file từ S3/local và trích xuất text + regex parser chạy HOÀN TOÀN NGOÀI transaction DB.
 * 2. Chỉ mở transaction ngắn thông qua TransactionTemplate khi ghi nhận trạng thái vào database.
 * 3. Chặn các file lỗi / không chữ / mã hóa với CvParsingException rõ ràng theo tiếng Việt.
 * 4. Idempotency: Nếu content_hash và prompt_version ('v2-rule-based') không đổi, bỏ qua tính toán lại.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuleBasedCvAnalysisService {

    public static final String PROMPT_VERSION = "v2-rule-based";
    private static final long MAX_PDF_SIZE_BYTES = 10 * 1024 * 1024; // 10MB

    private final CvRepository cvRepository;
    private final CvPdfFileRepository cvPdfFileRepository;
    private final CvAnalysisRepository cvAnalysisRepository;
    private final PdfTextExtractor pdfTextExtractor;
    private final S3Client s3Client;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;

    private final CvCareerObjectiveRepository cvCareerObjectiveRepository;
    private final CvSkillGroupRepository cvSkillGroupRepository;
    private final CvWorkExperienceRepository cvWorkExperienceRepository;
    private final CvEducationRepository cvEducationRepository;
    private final CvProjectRepository cvProjectRepository;
    private final CvCertificateRepository cvCertificateRepository;
    private final CvAwardRepository cvAwardRepository;
    private final CvHobbyRepository cvHobbyRepository;
    private final CvMoreRepository cvMoreRepository;
    private final CandidateLinkRepository candidateLinkRepository;

    @Value("${app.upload.dir:uploads}")
    private String uploadDir;

    /**
     * Phân tích CV đồng bộ và kích hoạt trạng thái tìm việc (is_public = true).
     */
    public CvAnalysisResponse analyzeAndPublish(Long candidateId, Long cvId) {
        return processCvAnalysis(candidateId, cvId, true);
    }

    /**
     * Phân tích CV theo yêu cầu (chấm điểm) mà không đổi trạng thái is_public.
     */
    public CvAnalysisResponse analyzeCv(Long candidateId, Long cvId) {
        return processCvAnalysis(candidateId, cvId, false);
    }

    private CvAnalysisResponse processCvAnalysis(Long candidateId, Long cvId, boolean makePublic) {
        // 1. Kiểm tra tồn tại CV (Ngoài transaction, fetch sẵn candidate để tránh LazyInitializationException)
        Cv cv;
        if (candidateId != null) {
            cv = cvRepository.findWithCandidateByIdAndCandidateId(cvId, candidateId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy CV của ứng viên này"));
        } else {
            cv = cvRepository.findWithCandidateById(cvId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy CV"));
        }

        // 2. Trích xuất nội dung văn bản (NGOÀI TRANSACTION)
        String cvText = extractCvText(cvId, cv);
        if (cvText == null || cvText.trim().length() < 50) {
            throw new CvParsingException(
                    CvParsingException.ErrorCode.NO_TEXT,
                    "Nội dung CV quá ngắn hoặc không trích xuất được văn bản (tối thiểu 50 ký tự). Vui lòng kiểm tra lại file PDF hoặc thông tin đã nhập."
            );
        }

        String contentHash = sha256Hex(cvText);

        // 3. Kiểm tra xem đã có bản phân tích v2-rule-based với cùng nội dung chưa
        Optional<CvAnalysis> existingOpt = cvAnalysisRepository.findByCv_Id(cvId);
        if (existingOpt.isPresent()) {
            CvAnalysis existing = existingOpt.get();
            if ("completed".equalsIgnoreCase(existing.getAnalysisStatus())
                    && PROMPT_VERSION.equals(existing.getPromptVersion())
                    && contentHash.equals(existing.getContentHash())) {
                log.info("CV ID {} đã được phân tích rule-based với cùng nội dung. Bỏ qua parse lại.", cvId);
                if (makePublic) {
                    setPublicInShortTransaction(cv.getCandidate() != null ? cv.getCandidate().getId() : null, cvId);
                }
                return CvAnalysisResponse.fromEntity(existing);
            }
        }

        // 4. Thực thi Core Parser Engine (Java + Regex)
        String candidateName = (cv.getCandidate() != null && cv.getCandidate().getFullname() != null)
                ? cv.getCandidate().getFullname()
                : "Ứng viên";

        ParsedCvResult parsed = parseCvText(cvText, candidateName);
        String summary = parsed.summary();
        RuleBasedScoringEngine.ScoringResult scoringResult = parsed.scoringResult();
        ObjectNode parsedData = parsed.parsedData();
        List<String> skills = parsed.skills();

        // 6. Lưu vào cơ sở dữ liệu (TRANSACTION NGẮN)
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        CvAnalysis savedAnalysis = txTemplate.execute(txStatus -> {
            Cv targetCv = cvRepository.findWithCandidateById(cvId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy CV"));

            if (makePublic) {
                Long candId = targetCv.getCandidate() != null ? targetCv.getCandidate().getId() : candidateId;
                if (candId != null) {
                    cvRepository.resetOtherPublicCvs(candId, cvId);
                }
                targetCv.setIsPublic(true);
                cvRepository.save(targetCv);
            }

            CvAnalysis analysis = cvAnalysisRepository.findByCv_Id(cvId)
                    .orElseGet(() -> CvAnalysis.builder().cv(targetCv).build());

            analysis.setParsedData(parsedData);
            analysis.setSummary(summary);
            analysis.setQualityScore(scoringResult.qualityScore());
            analysis.setSuggestions(scoringResult.suggestions());
            analysis.setAnalysisStatus("completed");
            analysis.setPromptVersion(PROMPT_VERSION);
            analysis.setContentHash(contentHash);
            analysis.setAttemptCount(0);
            analysis.setLastError(null);
            analysis.setAnalyzedAt(LocalDateTime.now());
            analysis.setUpdatedAt(LocalDateTime.now());

            return cvAnalysisRepository.save(analysis);
        });

        log.info("Phân tích rule-based thành công cho CV ID {}: QualityScore={}, Skills={}",
                cvId, scoringResult.qualityScore(), skills.size());

        return CvAnalysisResponse.fromEntity(savedAnalysis);
    }

    private void setPublicInShortTransaction(Long candidateId, Long cvId) {
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.executeWithoutResult(status -> {
            Cv cv = cvRepository.findWithCandidateById(cvId).orElse(null);
            if (cv != null) {
                if (candidateId != null) {
                    cvRepository.resetOtherPublicCvs(candidateId, cvId);
                }
                cv.setIsPublic(true);
                cvRepository.save(cv);
            }
        });
    }

    public String extractCvText(Long cvId, Cv cv) {
        Optional<CvPdfFile> currentPdfOpt = cvPdfFileRepository.findByCvIdAndIsCurrentTrue(cvId);

        if (currentPdfOpt.isPresent()) {
            CvPdfFile pdf = currentPdfOpt.get();
            if (pdf.getFileSizeBytes() != null && pdf.getFileSizeBytes() > MAX_PDF_SIZE_BYTES) {
                throw new CvParsingException(
                        CvParsingException.ErrorCode.TOO_LARGE,
                        "File PDF vượt quá dung lượng cho phép (tối đa 10MB)."
                );
            }

            byte[] pdfBytes = readPdfBytes(pdf);
            try {
                return pdfTextExtractor.extractText(pdfBytes);
            } catch (ResponseStatusException rse) {
                String reason = rse.getReason() != null ? rse.getReason().toLowerCase() : "";
                if (reason.contains("khóa") || reason.contains("permission") || reason.contains("trích xuất")) {
                    throw new CvParsingException(
                            CvParsingException.ErrorCode.ENCRYPTED,
                            "File PDF bị khóa mật khẩu hoặc có cơ chế bảo vệ quyền trích xuất văn bản.",
                            rse
                    );
                } else if (reason.contains("trống")) {
                    throw new CvParsingException(
                            CvParsingException.ErrorCode.NO_TEXT,
                            "File PDF không chứa văn bản có thể trích xuất.",
                            rse
                    );
                } else {
                    throw new CvParsingException(
                            CvParsingException.ErrorCode.PARSE_ERROR,
                            "Không thể đọc file PDF: " + (rse.getReason() != null ? rse.getReason() : rse.getMessage()),
                            rse
                    );
                }
            } catch (Exception ex) {
                throw new CvParsingException(
                        CvParsingException.ErrorCode.PARSE_ERROR,
                        "Lỗi khi xử lý file PDF: " + ex.getMessage(),
                        ex
                );
            }
        }

        // Web-created CV: trích xuất từ các bảng chi tiết DB
        String dbText = buildCvTextFromDatabase(cvId, cv);
        if (dbText != null && dbText.trim().length() >= 50) {
            return dbText.trim();
        }

        throw new CvParsingException(
                CvParsingException.ErrorCode.NO_PDF,
                "CV chưa có file PDF đính kèm. Vui lòng tải lên file PDF hoặc hoàn thiện các mục thông tin trước khi bật tìm việc."
        );
    }

    private byte[] readPdfBytes(CvPdfFile pdf) {
        Path localPath = Paths.get(uploadDir, pdf.getObjectKey());
        if (Files.exists(localPath)) {
            try {
                return Files.readAllBytes(localPath);
            } catch (IOException e) {
                log.error("Lỗi khi đọc file PDF cục bộ: {}", localPath.toAbsolutePath(), e);
                throw new CvParsingException(CvParsingException.ErrorCode.PARSE_ERROR, "Không thể đọc file PDF từ máy chủ", e);
            }
        }

        if (s3Client != null && !"local".equalsIgnoreCase(pdf.getBucketName()) && pdf.getBucketName() != null) {
            try {
                GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                        .bucket(pdf.getBucketName())
                        .key(pdf.getObjectKey())
                        .build();
                return s3Client.getObjectAsBytes(getObjectRequest).asByteArray();
            } catch (Exception ex) {
                log.error("Lỗi khi tải file PDF từ AWS S3: bucket={}, key={}", pdf.getBucketName(), pdf.getObjectKey(), ex);
                throw new CvParsingException(CvParsingException.ErrorCode.PARSE_ERROR, "Không thể tải file PDF từ bộ lưu trữ đám mây: " + ex.getMessage(), ex);
            }
        }

        throw new CvParsingException(CvParsingException.ErrorCode.NO_PDF, "Không tìm thấy tệp PDF của CV trên hệ thống");
    }

    public String buildCvTextFromDatabase(Long cvId, Cv cv) {
        StringBuilder sb = new StringBuilder();
        if (cv.getTitle() != null && !cv.getTitle().isBlank()) {
            sb.append("Tiêu đề CV: ").append(cv.getTitle().trim()).append("\n\n");
        }

        cvCareerObjectiveRepository.findByCvId(cvId).ifPresent(obj -> {
            if (obj.getContent() != null && !obj.getContent().isBlank()) {
                sb.append("=== MỤC TIÊU NGHỀ NGHIỆP ===\n")
                  .append(obj.getContent().trim()).append("\n\n");
            }
        });

        List<CvSkillGroup> skills = cvSkillGroupRepository.findAllByCvIdOrderByDisplayOrderAscIdAsc(cvId);
        if (!skills.isEmpty()) {
            sb.append("=== KỸ NĂNG ===\n");
            for (CvSkillGroup sg : skills) {
                sb.append("- ").append(sg.getTitle()).append(": ").append(sg.getContent()).append("\n");
            }
            sb.append("\n");
        }

        List<CvWorkExperience> experiences = cvWorkExperienceRepository.findByCv_IdOrderByStartDateDesc(cvId);
        if (!experiences.isEmpty()) {
            sb.append("=== KINH NGHIỆM LÀM VIỆC ===\n");
            for (CvWorkExperience exp : experiences) {
                sb.append("- Công ty: ").append(exp.getCompanyName())
                  .append(" | Vị trí: ").append(exp.getPosition())
                  .append(" (").append(exp.getStartDate()).append(" đến ")
                  .append(Boolean.TRUE.equals(exp.getIsCurrent()) ? "Hiện tại" : exp.getEndDate()).append(")\n");
                if (exp.getDescription() != null && !exp.getDescription().isBlank()) {
                    sb.append("  Mô tả: ").append(exp.getDescription().trim()).append("\n");
                }
            }
            sb.append("\n");
        }

        List<CvEducation> educations = cvEducationRepository.findByCv_IdOrderByStartDateDesc(cvId);
        if (!educations.isEmpty()) {
            sb.append("=== HỌC VẤN ===\n");
            for (CvEducation edu : educations) {
                sb.append("- Trường: ").append(edu.getSchoolName())
                  .append(" (").append(edu.getStartDate()).append(" đến ").append(edu.getEndDate()).append(")\n");
                if (edu.getRank() != null && !edu.getRank().isBlank()) {
                    sb.append("  Xếp loại: ").append(edu.getRank()).append("\n");
                }
                if (edu.getAchivements() != null && !edu.getAchivements().isBlank()) {
                    sb.append("  Thành tựu: ").append(edu.getAchivements().trim()).append("\n");
                }
            }
            sb.append("\n");
        }

        List<CvProject> projects = cvProjectRepository.findAllByCvIdOrderByStartDateDesc(cvId);
        if (!projects.isEmpty()) {
            sb.append("=== DỰ ÁN TIÊU BIỂU ===\n");
            for (CvProject proj : projects) {
                sb.append("- Dự án: ").append(proj.getProjectName())
                  .append(" | Vai trò: ").append(proj.getRole()).append("\n");
                if (proj.getTechnologies() != null && !proj.getTechnologies().isBlank()) {
                    sb.append("  Công nghệ: ").append(proj.getTechnologies()).append("\n");
                }
                if (proj.getDescription() != null && !proj.getDescription().isBlank()) {
                    sb.append("  Mô tả: ").append(proj.getDescription().trim()).append("\n");
                }
            }
            sb.append("\n");
        }

        List<CvCertificate> certificates = cvCertificateRepository.findAllByCvIdOrderByCertificateDateDesc(cvId);
        if (!certificates.isEmpty()) {
            sb.append("=== CHỨNG CHỈ ===\n");
            for (CvCertificate cert : certificates) {
                sb.append("- ").append(cert.getCertificateName())
                  .append(" (").append(cert.getCertificateDate()).append(")\n");
            }
            sb.append("\n");
        }

        List<CvAward> awards = cvAwardRepository.findAllByCvIdOrderByAwardDateDesc(cvId);
        if (!awards.isEmpty()) {
            sb.append("=== GIẢI THƯỞNG ===\n");
            for (CvAward award : awards) {
                sb.append("- ").append(award.getAwardName());
                if (award.getAwardDate() != null) {
                    sb.append(" (").append(award.getAwardDate()).append(")");
                }
                if (award.getDescription() != null && !award.getDescription().isBlank()) {
                    sb.append(": ").append(award.getDescription().trim());
                }
                sb.append("\n");
            }
            sb.append("\n");
        }

        List<CvHobby> hobbies = cvHobbyRepository.findAllByCvIdOrderByIdAsc(cvId);
        if (!hobbies.isEmpty()) {
            List<String> names = hobbies.stream()
                    .map(CvHobby::getHobbyName)
                    .filter(h -> h != null && !h.isBlank())
                    .toList();
            if (!names.isEmpty()) {
                sb.append("=== SỞ THÍCH ===\n");
                sb.append(String.join(", ", names)).append("\n\n");
            }
        }

        List<CvMore> mores = cvMoreRepository.findByCv_IdOrderByIdAsc(cvId);
        if (!mores.isEmpty()) {
            for (CvMore more : mores) {
                String secTitle = (more.getTitle() != null && !more.getTitle().isBlank())
                        ? more.getTitle().trim().toUpperCase()
                        : "MỤC BỔ SUNG";
                sb.append("=== ").append(secTitle).append(" ===\n");
                if (more.getContent() != null && !more.getContent().isBlank()) {
                    sb.append(more.getContent().trim()).append("\n");
                }
                sb.append("\n");
            }
        }

        if (cv.getCandidate() != null && cv.getCandidate().getId() != null) {
            List<CandidateLink> links = candidateLinkRepository.findAllByCandidate_IdOrderByIdAsc(cv.getCandidate().getId());
            if (!links.isEmpty()) {
                sb.append("=== LIÊN KẾT NGOÀI ===\n");
                for (CandidateLink link : links) {
                    if (link.getType() != null && !link.getType().isBlank()) {
                        sb.append("- ").append(link.getType().trim()).append(": có\n");
                    }
                }
                sb.append("\n");
            }
        }

        return sb.toString().trim();
    }

    public record ParsedCvResult(
            List<String> skills,
            ExperienceParser.ExperienceResult expResult,
            Double yearsExperience,
            String educationLevel,
            List<String> jobTitles,
            String seniority,
            String location,
            String industry,
            String summary,
            RuleBasedScoringEngine.ScoringResult scoringResult,
            ObjectNode parsedData
    ) {}

    public ParsedCvResult parseCvText(String cvText, String candidateName) {
        String safeName = (candidateName != null && !candidateName.isBlank()) ? candidateName : "Ứng viên";

        List<String> skills = SkillDictionary.extractSkills(cvText);
        ExperienceParser.ExperienceResult expResult = ExperienceParser.parseExperience(cvText);
        Double yearsExperience = expResult.yearsExperience();
        String educationLevel = EducationParser.parseEducation(cvText);
        List<String> jobTitles = JobTitleParser.extractJobTitles(cvText);
        String seniority = JobTitleParser.parseSeniority(cvText, yearsExperience);
        String location = ProfileMetadataParser.extractLocation(cvText);
        String industry = ProfileMetadataParser.detectIndustry(skills, jobTitles);

        String summary = SummaryGenerator.generateSummary(
                safeName,
                jobTitles,
                yearsExperience,
                seniority,
                skills,
                educationLevel,
                industry,
                location
        );

        RuleBasedScoringEngine.ScoringResult scoringResult = RuleBasedScoringEngine.evaluateCv(
                cvText,
                safeName,
                skills,
                yearsExperience,
                educationLevel
        );

        ObjectNode parsedData = buildParsedDataJson(
                safeName,
                skills,
                expResult,
                educationLevel,
                jobTitles,
                seniority,
                location,
                industry,
                scoringResult
        );

        return new ParsedCvResult(
                skills,
                expResult,
                yearsExperience,
                educationLevel,
                jobTitles,
                seniority,
                location,
                industry,
                summary,
                scoringResult,
                parsedData
        );
    }

    private ObjectNode buildParsedDataJson(
            String candidateName,
            List<String> skills,
            ExperienceParser.ExperienceResult expResult,
            String educationLevel,
            List<String> jobTitles,
            String seniority,
            String location,
            String industry,
            RuleBasedScoringEngine.ScoringResult scoringResult
    ) {
        ObjectNode root = objectMapper.createObjectNode();

        // 1. personalInfo
        ObjectNode personalInfo = objectMapper.createObjectNode();
        personalInfo.put("name", candidateName);
        personalInfo.put("location", location);
        personalInfo.put("industry", industry);
        personalInfo.put("yearsExperience", expResult.yearsExperience());
        personalInfo.put("educationLevel", educationLevel);
        personalInfo.put("seniority", seniority);
        root.set("personalInfo", personalInfo);

        // 2. searchProfile: chuẩn hóa cho GIN index và query JSONB
        ObjectNode searchProfile = objectMapper.createObjectNode();
        ArrayNode skillsNode = objectMapper.createArrayNode();
        skills.forEach(skillsNode::add);
        searchProfile.set("skills", skillsNode);

        searchProfile.put("yearsExperience", expResult.yearsExperience());
        searchProfile.put("educationLevel", educationLevel);
        searchProfile.put("seniority", seniority);
        searchProfile.put("location", location);
        searchProfile.put("industry", industry);

        ArrayNode titlesNode = objectMapper.createArrayNode();
        jobTitles.forEach(titlesNode::add);
        searchProfile.set("jobTitles", titlesNode);
        root.set("searchProfile", searchProfile);

        // 3. scoring
        ObjectNode scoringNode = objectMapper.createObjectNode();
        scoringNode.put("qualityScore", scoringResult.qualityScore());
        scoringNode.put("skillScore", scoringResult.skillScore());
        scoringNode.put("experienceScore", scoringResult.experienceScore());
        scoringNode.put("educationScore", scoringResult.educationScore());
        scoringNode.put("formatScore", scoringResult.formatScore());
        root.set("scoring", scoringNode);

        return root;
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception e) {
            throw new RuntimeException("Lỗi tính toán SHA-256", e);
        }
    }
}
