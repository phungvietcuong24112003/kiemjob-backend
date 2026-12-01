package com.kiemjob.backend.service.cvparser;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kiemjob.backend.ai.util.PdfTextExtractor;
import com.kiemjob.backend.dto.cv.CvAnalysisResponse;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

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
public class RuleBasedCvAnalysisService {

    public static final String PARSER_VERSION = "v3-rule-based";
    private static final long MAX_PDF_SIZE_BYTES = 10 * 1024 * 1024; // 10MB
    private static final DateTimeFormatter MONTH_YEAR_FORMATTER = DateTimeFormatter.ofPattern("MM/yyyy");
    private final ConcurrentHashMap<Long, ReentrantLock> cvAnalysisLocks = new ConcurrentHashMap<>();

    private final CvRepository cvRepository;
    private final CvPdfFileRepository cvPdfFileRepository;
    private final CvAnalysisRepository cvAnalysisRepository;
    private final PdfTextExtractor pdfTextExtractor;
    private final ObjectProvider<S3Client> s3ClientProvider;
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

    @Autowired
    public RuleBasedCvAnalysisService(
            CvRepository cvRepository,
            CvPdfFileRepository cvPdfFileRepository,
            CvAnalysisRepository cvAnalysisRepository,
            PdfTextExtractor pdfTextExtractor,
            ObjectProvider<S3Client> s3ClientProvider,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            CvCareerObjectiveRepository cvCareerObjectiveRepository,
            CvSkillGroupRepository cvSkillGroupRepository,
            CvWorkExperienceRepository cvWorkExperienceRepository,
            CvEducationRepository cvEducationRepository,
            CvProjectRepository cvProjectRepository,
            CvCertificateRepository cvCertificateRepository,
            CvAwardRepository cvAwardRepository,
            CvHobbyRepository cvHobbyRepository,
            CvMoreRepository cvMoreRepository,
            CandidateLinkRepository candidateLinkRepository
    ) {
        this.cvRepository = cvRepository;
        this.cvPdfFileRepository = cvPdfFileRepository;
        this.cvAnalysisRepository = cvAnalysisRepository;
        this.pdfTextExtractor = pdfTextExtractor;
        this.s3ClientProvider = s3ClientProvider;
        this.objectMapper = objectMapper;
        this.transactionManager = transactionManager;
        this.cvCareerObjectiveRepository = cvCareerObjectiveRepository;
        this.cvSkillGroupRepository = cvSkillGroupRepository;
        this.cvWorkExperienceRepository = cvWorkExperienceRepository;
        this.cvEducationRepository = cvEducationRepository;
        this.cvProjectRepository = cvProjectRepository;
        this.cvCertificateRepository = cvCertificateRepository;
        this.cvAwardRepository = cvAwardRepository;
        this.cvHobbyRepository = cvHobbyRepository;
        this.cvMoreRepository = cvMoreRepository;
        this.candidateLinkRepository = candidateLinkRepository;
    }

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
            throw new CvParsingException(CvParsingException.ErrorCode.NO_TEXT);
        }

        String candidateName = (cv.getCandidate() != null && cv.getCandidate().getFullname() != null)
                ? cv.getCandidate().getFullname()
                : "Ứng viên";

        String contentHash = sha256Hex(PARSER_VERSION + "|" + candidateName + "|" + cvText);

        // 3. Kiểm tra xem đã có bản phân tích cùng phiên bản và đầu vào chưa
        Optional<CvAnalysis> existingOpt = cvAnalysisRepository.findByCv_Id(cvId);
        if (existingOpt.isPresent()) {
            CvAnalysis existing = existingOpt.get();
            if ("completed".equalsIgnoreCase(existing.getAnalysisStatus())
                    && PARSER_VERSION.equals(existing.getPromptVersion())
                    && contentHash.equals(existing.getContentHash())) {
                log.info("CV ID {} đã được phân tích rule-based với cùng nội dung. Bỏ qua parse lại.", cvId);
                if (makePublic) {
                    setPublicInShortTransaction(cv.getCandidate() != null ? cv.getCandidate().getId() : null, cvId);
                }
                return CvAnalysisResponse.fromEntity(existing);
            }
        }

        // 4. Thực thi Core Parser Engine (Java + Regex, ưu tiên dữ liệu có cấu trúc nếu là CV tạo trên web)

        boolean hasPdf = cvPdfFileRepository.findByCvIdAndIsCurrentTrue(cvId).isPresent();
        ParsedCvResult parsed;
        if (hasPdf) {
            parsed = parseCvText(cvText, candidateName);
        } else {
            ExperienceParser.ExperienceResult structuredExp = calculateExperienceFromDb(cvId, Clock.systemDefaultZone());
            String structuredEdu = detectEducationFromDb(cvId);
            parsed = parseCvText(cvText, candidateName, structuredExp, structuredEdu);
        }

        String summary = parsed.summary();
        RuleBasedScoringEngine.ScoringResult scoringResult = parsed.scoringResult();
        ObjectNode parsedData = parsed.parsedData();
        List<String> skills = parsed.skills();

        // 5. Lưu vào cơ sở dữ liệu (TRANSACTION NGẮN + LOCK THEO cvId CHỐNG RACE CONDITION)
        CvAnalysis savedAnalysis = saveCvAnalysisWithLock(
                cvId, candidateId, makePublic, contentHash,
                parsedData, summary, scoringResult
        );

        log.info("Phân tích rule-based thành công cho CV ID {}: QualityScore={}, Skills={}",
                cvId, scoringResult.qualityScore(), skills.size());

        return CvAnalysisResponse.fromEntity(savedAnalysis);
    }

    private CvAnalysis saveCvAnalysisWithLock(
            Long cvId,
            Long candidateId,
            boolean makePublic,
            String contentHash,
            ObjectNode parsedData,
            String summary,
            RuleBasedScoringEngine.ScoringResult scoringResult
    ) {
        ReentrantLock lock = cvAnalysisLocks.computeIfAbsent(cvId, k -> new ReentrantLock());
        lock.lock();
        try {
            try {
                return executeSaveCvAnalysisTransaction(
                        cvId, candidateId, makePublic, contentHash, parsedData, summary, scoringResult
                );
            } catch (DataIntegrityViolationException ex) {
                // Nếu DB có unique constraint và xảy ra đụng độ từ instance khác, đọc lại bản ghi hiện có và cập nhật 1 lần
                log.warn("Phát hiện xung đột lưu CvAnalysis cho CV ID {}, thử đọc lại và cập nhật: {}", cvId, ex.getMessage());
                return executeSaveCvAnalysisTransaction(
                        cvId, candidateId, makePublic, contentHash, parsedData, summary, scoringResult
                );
            }
        } finally {
            lock.unlock();
        }
    }

    private CvAnalysis executeSaveCvAnalysisTransaction(
            Long cvId,
            Long candidateId,
            boolean makePublic,
            String contentHash,
            ObjectNode parsedData,
            String summary,
            RuleBasedScoringEngine.ScoringResult scoringResult
    ) {
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        return txTemplate.execute(txStatus -> {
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
            analysis.setPromptVersion(PARSER_VERSION);
            analysis.setContentHash(contentHash);
            analysis.setAttemptCount(0);
            analysis.setLastError(null);
            analysis.setAnalyzedAt(LocalDateTime.now());
            analysis.setUpdatedAt(LocalDateTime.now());

            return cvAnalysisRepository.save(analysis);
        });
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
                // Không che PII để chấm điểm thông tin liên hệ trong bộ nhớ (không log, không lưu text thô)
                return pdfTextExtractor.extractText(pdfBytes, false);
            } catch (CvParsingException e) {
                throw e;
            } catch (Exception ex) {
                log.error("Lỗi khi trích xuất văn bản PDF cho CV ID {}: {}", cvId, ex.getMessage());
                throw new CvParsingException(CvParsingException.ErrorCode.PARSE_ERROR);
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
        String objectKey = pdf.getObjectKey();
        if (objectKey == null || objectKey.isBlank()) {
            throw new CvParsingException(CvParsingException.ErrorCode.NO_PDF);
        }

        Path uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path localPath = uploadRoot.resolve(objectKey).normalize();
        if (!localPath.startsWith(uploadRoot)) {
            log.warn("Phát hiện đường dẫn PDF không hợp lệ ngoài thư mục upload: {}", objectKey);
            throw new CvParsingException(CvParsingException.ErrorCode.NO_PDF);
        }

        if (Files.exists(localPath)) {
            try {
                return Files.readAllBytes(localPath);
            } catch (IOException e) {
                log.error("Lỗi khi đọc file PDF cục bộ: {}", localPath, e);
                throw new CvParsingException(CvParsingException.ErrorCode.PARSE_ERROR);
            }
        }

        S3Client s3 = s3ClientProvider != null ? s3ClientProvider.getIfAvailable() : null;
        if (s3 != null && !"local".equalsIgnoreCase(pdf.getBucketName()) && pdf.getBucketName() != null) {
            try {
                GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                        .bucket(pdf.getBucketName())
                        .key(objectKey)
                        .build();
                return s3.getObjectAsBytes(getObjectRequest).asByteArray();
            } catch (Exception ex) {
                log.error("Lỗi khi tải file PDF từ AWS S3: bucket={}, key={}", pdf.getBucketName(), objectKey, ex);
                throw new CvParsingException(CvParsingException.ErrorCode.PARSE_ERROR);
            }
        }

        throw new CvParsingException(CvParsingException.ErrorCode.NO_PDF);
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
                String title = safe(sg.getTitle());
                String content = safe(sg.getContent());
                if (title.isEmpty() && content.isEmpty()) continue;
                sb.append("- ");
                if (!title.isEmpty()) sb.append(title);
                if (!title.isEmpty() && !content.isEmpty()) sb.append(": ");
                if (!content.isEmpty()) sb.append(content);
                sb.append("\n");
            }
            sb.append("\n");
        }

        List<CvWorkExperience> experiences = cvWorkExperienceRepository.findByCv_IdOrderByStartDateDesc(cvId);
        if (!experiences.isEmpty()) {
            sb.append("=== KINH NGHIỆM LÀM VIỆC ===\n");
            for (CvWorkExperience exp : experiences) {
                String company = safe(exp.getCompanyName());
                String position = safe(exp.getPosition());
                String startStr = formatMonthYear(exp.getStartDate());
                String endStr = Boolean.TRUE.equals(exp.getIsCurrent()) ? "Hiện tại" : formatMonthYear(exp.getEndDate());

                sb.append("- Công ty: ").append(company.isEmpty() ? "Chưa cập nhật" : company);
                if (!position.isEmpty()) {
                    sb.append(" | Vị trí: ").append(position);
                }
                if (!startStr.isEmpty() || !endStr.isEmpty()) {
                    sb.append(" (").append(startStr.isEmpty() ? "?" : startStr)
                      .append(" - ").append(endStr.isEmpty() ? "?" : endStr).append(")");
                }
                sb.append("\n");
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
                String school = safe(edu.getSchoolName());
                String startStr = formatMonthYear(edu.getStartDate());
                String endStr = formatMonthYear(edu.getEndDate());
                sb.append("- Trường: ").append(school.isEmpty() ? "Chưa cập nhật" : school);
                if (!startStr.isEmpty() || !endStr.isEmpty()) {
                    sb.append(" (").append(startStr.isEmpty() ? "?" : startStr)
                      .append(" - ").append(endStr.isEmpty() ? "?" : endStr).append(")");
                }
                sb.append("\n");
                if (edu.getRank() != null && !edu.getRank().isBlank()) {
                    sb.append("  Xếp loại: ").append(edu.getRank().trim()).append("\n");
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
                String projName = safe(proj.getProjectName());
                String role = safe(proj.getRole());
                sb.append("- Dự án: ").append(projName.isEmpty() ? "Chưa cập nhật" : projName);
                if (!role.isEmpty()) {
                    sb.append(" | Vai trò: ").append(role);
                }
                sb.append("\n");
                if (proj.getTechnologies() != null && !proj.getTechnologies().isBlank()) {
                    sb.append("  Công nghệ: ").append(proj.getTechnologies().trim()).append("\n");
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
                String certName = safe(cert.getCertificateName());
                if (certName.isEmpty()) continue;
                sb.append("- ").append(certName);
                String certDate = formatMonthYear(cert.getCertificateDate());
                if (!certDate.isEmpty()) {
                    sb.append(" (").append(certDate).append(")");
                }
                sb.append("\n");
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
        return parseCvText(cvText, candidateName, null, null);
    }

    public ParsedCvResult parseCvText(
            String cvText,
            String candidateName,
            ExperienceParser.ExperienceResult overrideExp,
            String overrideEducation
    ) {
        String safeName = (candidateName != null && !candidateName.isBlank()) ? candidateName : "Ứng viên";

        List<String> skills = SkillDictionary.extractSkills(cvText);
        ExperienceParser.ExperienceResult expResult = (overrideExp != null)
                ? overrideExp
                : ExperienceParser.parseExperience(cvText);
        Double yearsExperience = expResult.yearsExperience();
        String educationLevel = (overrideEducation != null && !overrideEducation.isBlank())
                ? overrideEducation
                : EducationParser.parseEducation(cvText);
        List<String> jobTitles = JobTitleParser.extractJobTitles(cvText);
        String seniority = JobTitleParser.parseSeniorityFromExperience(cvText, expResult);
        String location = ProfileMetadataParser.extractLocation(cvText);
        String industry = ProfileMetadataParser.detectIndustry(skills, jobTitles, cvText);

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

    private ExperienceParser.ExperienceResult calculateExperienceFromDb(Long cvId, Clock clock) {
        List<CvWorkExperience> experiences = cvWorkExperienceRepository.findByCv_IdOrderByStartDateDesc(cvId);
        if (experiences == null || experiences.isEmpty()) {
            return new ExperienceParser.ExperienceResult(0.0, false, "", false);
        }

        LocalDate today = LocalDate.now(clock != null ? clock : Clock.systemDefaultZone());
        int currentTotalMonths = today.getYear() * 12 + today.getMonthValue();
        List<int[]> intervals = new ArrayList<>();

        for (CvWorkExperience exp : experiences) {
            if (exp.getStartDate() == null) continue;
            int startTotal = exp.getStartDate().getYear() * 12 + exp.getStartDate().getMonthValue();
            int endTotal;
            if (Boolean.TRUE.equals(exp.getIsCurrent())) {
                endTotal = currentTotalMonths;
            } else if (exp.getEndDate() != null) {
                endTotal = exp.getEndDate().getYear() * 12 + exp.getEndDate().getMonthValue();
            } else {
                continue;
            }
            if (startTotal <= endTotal && exp.getStartDate().getYear() >= 1980 && endTotal <= currentTotalMonths + 12) {
                intervals.add(new int[]{startTotal, endTotal});
            }
        }

        if (intervals.isEmpty()) {
            return new ExperienceParser.ExperienceResult(0.0, true, "", false);
        }

        intervals.sort(Comparator.comparingInt(a -> a[0]));
        List<int[]> merged = new ArrayList<>();
        int[] current = new int[]{intervals.get(0)[0], intervals.get(0)[1]};
        for (int i = 1; i < intervals.size(); i++) {
            int[] next = intervals.get(i);
            if (next[0] <= current[1] + 1) {
                current[1] = Math.max(current[1], next[1]);
            } else {
                merged.add(current);
                current = new int[]{next[0], next[1]};
            }
        }
        merged.add(current);

        int totalMonths = 0;
        for (int[] inv : merged) {
            totalMonths += Math.max(1, inv[1] - inv[0] + 1);
        }
        double years = Math.min(40.0, Math.round((totalMonths / 12.0) * 10.0) / 10.0);
        return new ExperienceParser.ExperienceResult(years, true, "", true);
    }

    private String detectEducationFromDb(Long cvId) {
        List<CvEducation> educations = cvEducationRepository.findByCv_IdOrderByStartDateDesc(cvId);
        if (educations == null || educations.isEmpty()) {
            return "khac";
        }
        StringBuilder eduText = new StringBuilder("=== HỌC VẤN ===\n");
        for (CvEducation edu : educations) {
            eduText.append(safe(edu.getSchoolName())).append(" ")
                   .append(safe(edu.getRank())).append(" ")
                   .append(safe(edu.getAchivements())).append("\n");
        }
        return EducationParser.parseEducation(eduText.toString());
    }

    private static String safe(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String formatMonthYear(LocalDate date) {
        return date == null ? "" : date.format(MONTH_YEAR_FORMATTER);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("Lỗi tính toán SHA-256", e);
        }
    }
}
