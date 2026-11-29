package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kiemjob.backend.dto.ai.cvcheck.PythonCvAnalyzeResponse;
import com.kiemjob.backend.dto.application.ApplicationAiScoreResponse;
import com.kiemjob.backend.dto.cv.CvAnalysisRequest;
import com.kiemjob.backend.dto.cv.CvAnalysisResponse;
import com.kiemjob.backend.dto.cv.CvScoreRequest;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.ai.PythonCvCheckClient;
import com.kiemjob.backend.service.ai.cache.ApplicationAiScoreCache;
import com.kiemjob.backend.service.cvparser.CvParsingException;
import com.kiemjob.backend.service.cvparser.RuleBasedCvAnalysisService;
import com.kiemjob.backend.service.cvparser.SkillDictionary;
import com.kiemjob.backend.service.cvparser.WeightedMatchingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class CvAnalysisService {

    public static final String PROMPT_VERSION = RuleBasedCvAnalysisService.PROMPT_VERSION;
    public static final String PYTHON_PROMPT_VERSION = "v1-python-rule-based";

    private final CvAnalysisRepository analysisRepository;
    private final CvRepository cvRepository;
    private final ApplicationRepository applicationRepository;
    private final JobSkillRepository jobSkillRepository;
    private final JobPostSpecializationRepository jobPostSpecializationRepository;
    private final ApplicationAiScoreCache aiScoreCache;
    private final CurrentUserService currentUserService;
    private final CvOwnershipService cvOwnershipService;
    private final RuleBasedCvAnalysisService ruleBasedCvAnalysisService;
    private final PythonCvCheckClient pythonCvCheckClient;
    private final ObjectMapper objectMapper;

    /**
     * Chấm điểm và phân tích CV bằng Python AI Service (Thang 100 điểm, 8 tiêu chí).
     */
    @Transactional
    public CvAnalysisResponse scoreCv(Long candidateId, Long cvId, CvScoreRequest request) {
        cvOwnershipService.checkCvWriteAccess(cvId, candidateId);
        Cv cv = getOwnedCv(candidateId, cvId);

        // 1. Trích xuất text từ CV (PDFBox từ S3/local hoặc từ cơ sở dữ liệu nếu CV web)
        String cvText = ruleBasedCvAnalysisService.extractCvText(cvId, cv);
        if (cvText == null || cvText.trim().length() < 50) {
            throw new CvParsingException(
                    CvParsingException.ErrorCode.NO_TEXT,
                    "Nội dung CV quá ngắn hoặc không trích xuất được văn bản (tối thiểu 50 ký tự). Vui lòng kiểm tra lại file PDF."
            );
        }

        String contentHash = RuleBasedCvAnalysisService.sha256Hex(cvText);

        // 2. Kiểm tra bộ nhớ đệm (Idempotency): Nếu đã chấm điểm v1-python-rule-based với cùng hash và status=completed
        Optional<CvAnalysis> existingOpt = analysisRepository.findByCv_Id(cvId);
        if (existingOpt.isPresent()) {
            CvAnalysis existing = existingOpt.get();
            if ("completed".equalsIgnoreCase(existing.getAnalysisStatus())
                    && PYTHON_PROMPT_VERSION.equals(existing.getPromptVersion())
                    && contentHash.equals(existing.getContentHash())) {
                log.info("CV ID {} đã được chấm điểm bằng Python AI Service với cùng nội dung (hash={}). Trả về kết quả cached.", cvId, contentHash);
                return CvAnalysisResponse.fromEntity(existing);
            }
        }

        // 3. Gọi sang Python AI Service
        try {
            PythonCvAnalyzeResponse aiRes = pythonCvCheckClient.analyzeCv(cvText);

            // Xây dựng JSON parsedData lưu trữ
            ObjectNode parsedData;
            if (aiRes.getParsedData() != null && aiRes.getParsedData().isObject()) {
                parsedData = (ObjectNode) aiRes.getParsedData().deepCopy();
            } else {
                parsedData = objectMapper.createObjectNode();
            }

            if (aiRes.getScoring() != null && !parsedData.has("scoring")) {
                parsedData.set("scoring", aiRes.getScoring());
            }
            if (aiRes.getPersonalInfo() != null && !parsedData.has("personalInfo")) {
                parsedData.set("personalInfo", aiRes.getPersonalInfo());
            }

            if (!parsedData.has("searchProfile")) {
                ObjectNode searchProfile = objectMapper.createObjectNode();
                ArrayNode skillsNode = objectMapper.createArrayNode();
                if (aiRes.getSkills() != null) {
                    aiRes.getSkills().forEach(skillsNode::add);
                }
                searchProfile.set("skills", skillsNode);
                if (aiRes.getExperience() != null) {
                    searchProfile.set("yearsExperience", aiRes.getExperience().path("yearsExperience"));
                    searchProfile.set("seniority", aiRes.getExperience().path("seniority"));
                    searchProfile.set("jobTitles", aiRes.getExperience().path("jobTitles"));
                }
                if (aiRes.getEducation() != null) {
                    searchProfile.set("educationLevel", aiRes.getEducation().path("educationLevel"));
                }
                if (aiRes.getPersonalInfo() != null) {
                    searchProfile.set("location", aiRes.getPersonalInfo().path("location"));
                }
                List<String> titleList = new ArrayList<>();
                if (aiRes.getExperience() != null && aiRes.getExperience().path("jobTitles").isArray()) {
                    aiRes.getExperience().path("jobTitles").forEach(n -> {
                        if (n.isTextual()) titleList.add(n.asText());
                    });
                }
                String detectedIndustry = com.kiemjob.backend.service.cvparser.ProfileMetadataParser.detectIndustry(
                        aiRes.getSkills(), titleList, aiRes.getSummary());
                searchProfile.put("industry", detectedIndustry);
                parsedData.set("searchProfile", searchProfile);
            }

            if (aiRes.getProjects() != null && !parsedData.has("projects")) {
                parsedData.set("projects", aiRes.getProjects());
            }
            if (aiRes.getCertificates() != null && !parsedData.has("certificates")) {
                ArrayNode certsNode = objectMapper.createArrayNode();
                aiRes.getCertificates().forEach(certsNode::add);
                parsedData.set("certificates", certsNode);
            }

            ArrayNode strengthsNode = objectMapper.createArrayNode();
            if (aiRes.getStrengths() != null && !aiRes.getStrengths().isEmpty()) {
                aiRes.getStrengths().forEach(strengthsNode::add);
            } else {
                // Fallback: Trích xuất ưu điểm từ các tiêu chí chấm điểm đạt >= 75%
                JsonNode scoringNode = parsedData.path("scoring");
                if (scoringNode.isObject()) {
                    scoringNode.fields().forEachRemaining(entry -> {
                        JsonNode item = entry.getValue();
                        if (item.isObject()) {
                            double score = item.path("score").asDouble(0.0);
                            double maxScore = item.path("maxScore").asDouble(10.0);
                            if (maxScore > 0 && (score / maxScore) >= 0.75) {
                                String reason = item.path("reason").asText("");
                                if (!reason.isBlank() && !reason.toLowerCase().contains("thiếu") && !reason.toLowerCase().contains("sơ sài")) {
                                    strengthsNode.add(reason);
                                }
                            }
                        }
                    });
                }
            }
            parsedData.set("strengths", strengthsNode);

            ArrayNode weaknessesNode = objectMapper.createArrayNode();
            if (aiRes.getWeaknesses() != null && !aiRes.getWeaknesses().isEmpty()) {
                aiRes.getWeaknesses().forEach(weaknessesNode::add);
            } else {
                // Fallback: Trích xuất hạn chế từ các tiêu chí chấm điểm < 60%
                JsonNode scoringNode = parsedData.path("scoring");
                if (scoringNode.isObject()) {
                    scoringNode.fields().forEachRemaining(entry -> {
                        JsonNode item = entry.getValue();
                        if (item.isObject()) {
                            double score = item.path("score").asDouble(0.0);
                            double maxScore = item.path("maxScore").asDouble(10.0);
                            if (maxScore > 0 && (score / maxScore) < 0.6) {
                                String reason = item.path("reason").asText("");
                                if (!reason.isBlank()) {
                                    weaknessesNode.add(reason);
                                }
                            }
                        }
                    });
                }
            }
            parsedData.set("weaknesses", weaknessesNode);

            if (aiRes.getLanguage() != null && !parsedData.has("language")) {
                parsedData.put("language", aiRes.getLanguage());
            }
            parsedData.put("algorithmVersion", aiRes.getAlgorithmVersion() != null ? aiRes.getAlgorithmVersion() : "v1-python-rule-based");
            parsedData.put("dataSource", "ai-service-check-cv");

            // Tính điểm BigDecimal
            BigDecimal qualityScore = aiRes.getQualityScore() != null
                    ? BigDecimal.valueOf(aiRes.getQualityScore()).setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            String suggestionsStr = (aiRes.getSuggestions() != null && !aiRes.getSuggestions().isEmpty())
                    ? String.join("\n", aiRes.getSuggestions())
                    : null;

            CvAnalysis analysis = existingOpt.orElseGet(() -> CvAnalysis.builder().cv(cv).build());
            analysis.setParsedData(parsedData);
            analysis.setSummary(aiRes.getSummary());
            analysis.setQualityScore(qualityScore);
            analysis.setSuggestions(suggestionsStr);
            analysis.setAnalysisStatus("completed");
            analysis.setPromptVersion(PYTHON_PROMPT_VERSION);
            analysis.setContentHash(contentHash);
            analysis.setAttemptCount(0);
            analysis.setLastError(null);
            analysis.setAnalyzedAt(LocalDateTime.now());
            analysis.setUpdatedAt(LocalDateTime.now());

            CvAnalysis saved = analysisRepository.save(analysis);
            log.info("Chấm điểm CV ID {} thành công qua Python AI Service: QualityScore={}", cvId, qualityScore);
            return CvAnalysisResponse.fromEntity(saved);

        } catch (Exception ex) {
            log.error("Lỗi khi gọi Python AI Service để chấm điểm CV ID {}: {}", cvId, ex.getMessage(), ex);

            CvAnalysis failedAnalysis = existingOpt.orElseGet(() -> CvAnalysis.builder().cv(cv).build());
            failedAnalysis.setAnalysisStatus("failed");
            failedAnalysis.setContentHash(contentHash);
            failedAnalysis.setPromptVersion(PYTHON_PROMPT_VERSION);
            failedAnalysis.setAttemptCount(failedAnalysis.getAttemptCount() + 1);
            String errorMsg = ex.getMessage();
            if (errorMsg != null && errorMsg.length() > 500) {
                errorMsg = errorMsg.substring(0, 500);
            }
            failedAnalysis.setLastError(errorMsg);
            failedAnalysis.setUpdatedAt(LocalDateTime.now());
            analysisRepository.save(failedAnalysis);

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Dịch vụ AI chấm điểm CV tạm thời không phản hồi. Vui lòng thử lại sau.",
                    ex
            );
        }
    }

    /**
     * Chấm điểm mức độ phù hợp giữa hồ sơ ứng tuyển (Application) và tin tuyển dụng (JobPost)
     * sử dụng Weighted Matching Algorithm.
     */
    public ApplicationAiScoreResponse scoreApplicationAgainstJob(Long applicationId) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển #" + applicationId));

        JobPost jobPost = application.getJobPost();
        Cv cv = application.getCv();
        if (jobPost == null || cv == null) {
            log.error("Đơn ứng tuyển #{} thiếu thông tin JobPost hoặc CV", applicationId);
            return ApplicationAiScoreResponse.builder()
                    .applicationId(applicationId)
                    .status("FAILED")
                    .summary("Thiếu thông tin bài tuyển dụng hoặc CV để chấm điểm")
                    .scoredAt(LocalDateTime.now())
                    .cached(false)
                    .build();
        }

        // 1. Kiểm tra quyền: Chỉ admin hoặc recruiter cùng công ty với tin tuyển dụng
        if (!currentUserService.isAdmin()) {
            Recruiter recruiter = currentUserService.requireRecruiter();
            if (jobPost.getCompany() == null || recruiter.getCompanyId() == null
                    || !jobPost.getCompany().getId().equals(recruiter.getCompanyId())) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Bạn không có quyền chấm điểm đơn ứng tuyển này");
            }
        }

        // 2. Trích xuất text từ CV
        String cvText = ruleBasedCvAnalysisService.extractCvText(cv.getId(), cv);
        if (cvText == null || cvText.trim().length() < 50) {
            log.warn("CV ID #{} không đọc được văn bản (text rỗng hoặc < 50 ký tự)", cv.getId());
            return ApplicationAiScoreResponse.builder()
                    .applicationId(applicationId)
                    .status("NO_TEXT")
                    .summary("Không trích xuất được văn bản từ CV. Nếu file PDF là ảnh scan, vui lòng sử dụng file có văn bản có thể chọn hoặc nhập thủ công.")
                    .scoredAt(LocalDateTime.now())
                    .cached(false)
                    .build();
        }

        // 3. Chuẩn bị tiêu chí JobPost
        String jobTitle = (jobPost.getTitle() != null && !jobPost.getTitle().isBlank())
                ? jobPost.getTitle().trim() : "Vị trí tuyển dụng";
        String jobEducation = (jobPost.getEducationalRequirement() != null && !jobPost.getEducationalRequirement().isBlank())
                ? jobPost.getEducationalRequirement().trim() : "Không yêu cầu cụ thể";

        List<String> requiredSkillNames = new ArrayList<>();
        if (jobSkillRepository != null) {
            List<JobSkill> jobSkills = jobSkillRepository.findByJobPost_IdOrderByIdAsc(jobPost.getId());
            for (JobSkill js : jobSkills) {
                if (js.getSkill() != null && js.getSkill().getName() != null) {
                    requiredSkillNames.add(js.getSkill().getName());
                }
            }
        }
        if (jobPostSpecializationRepository != null) {
            List<JobPostSpecialization> specializations = jobPostSpecializationRepository
                    .findByJobPost_IdOrderBySpecialization_NameAsc(jobPost.getId());
            for (JobPostSpecialization s : specializations) {
                if (s.getSpecialization() != null && s.getSpecialization().getName() != null) {
                    requiredSkillNames.add(s.getSpecialization().getName());
                }
            }
        }

        // Cache key
        String cacheKey = applicationId + ":" + cv.getId() + ":" + jobPost.getId();
        if (aiScoreCache != null) {
            Optional<ApplicationAiScoreResponse> cached = aiScoreCache.get(cacheKey);
            if (cached.isPresent()) {
                return cached.get();
            }
        }

        // 4. Parse CV bằng Core Engine Rule-based
        String candidateName = (cv.getCandidate() != null && cv.getCandidate().getFullname() != null)
                ? cv.getCandidate().getFullname() : "Ứng viên";
        RuleBasedCvAnalysisService.ParsedCvResult parsedCv = ruleBasedCvAnalysisService.parseCvText(cvText, candidateName);

        // 5. Tính toán Weighted Matching
        WeightedMatchingService.MatchResult matchResult = WeightedMatchingService.calculateMatch(
                requiredSkillNames,
                null,
                jobTitle,
                jobEducation,
                null,
                parsedCv.skills(),
                parsedCv.yearsExperience(),
                parsedCv.jobTitles(),
                parsedCv.seniority(),
                parsedCv.educationLevel(),
                parsedCv.location(),
                parsedCv.scoringResult().qualityScore()
        );

        // 6. Xây dựng danh sách missing skills
        Set<String> matchedSet = new HashSet<>();
        for (String m : matchResult.matchedSkills()) {
            matchedSet.add(m.toLowerCase().trim());
        }
        List<Map<String, Object>> missingSkills = new ArrayList<>();
        for (String req : requiredSkillNames) {
            String norm = SkillDictionary.normalizeSkill(req);
            if (norm != null && !matchedSet.contains(norm) && !matchedSet.contains(req.toLowerCase().trim())) {
                missingSkills.add(Map.of("skill", req, "importance", "required"));
            }
        }

        int matchScore = matchResult.matchScore();
        int skillScore = parsedCv.scoringResult().skillScore();
        int experienceScore = parsedCv.scoringResult().experienceScore();
        int educationScore = parsedCv.scoringResult().educationScore();

        ApplicationAiScoreResponse response = ApplicationAiScoreResponse.builder()
                .applicationId(applicationId)
                .status("SUCCESS")
                .overallScore(matchScore)
                .skillScore(skillScore)
                .experienceScore(experienceScore)
                .educationScore(educationScore)
                .matchedSkills(new ArrayList<>(matchResult.matchedSkills()))
                .missingSkills(missingSkills)
                .strengths(List.of(Map.of("point", matchResult.reason())))
                .gaps(Collections.emptyList())
                .summary(matchResult.reason())
                .model("rule-based-weighted")
                .promptVersion(RuleBasedCvAnalysisService.PROMPT_VERSION)
                .scoredAt(LocalDateTime.now())
                .cached(false)
                .build();

        if (aiScoreCache != null) {
            aiScoreCache.put(cacheKey, response);
        }

        return response;
    }

    // =========================================================================
    // CRUD OPERATIONS
    // =========================================================================

    @Transactional
    public CvAnalysisResponse create(
            Long candidateId,
            Long cvId,
            CvAnalysisRequest request) {

        Cv cv = getOwnedCv(candidateId, cvId);

        CvAnalysis analysis = analysisRepository.findByCv_Id(cvId)
                .orElseGet(() -> CvAnalysis.builder()
                        .cv(cv)
                        .build());

        analysis.setParsedData(request.getParsedData());
        analysis.setSummary(request.getSummary());
        analysis.setQualityScore(request.getQualityScore());
        analysis.setSuggestions(normalize(request.getSuggestions()));

        String status = request.getAnalysisStatus();
        if (status != null && !status.isBlank()) {
            analysis.setAnalysisStatus(status.trim().toLowerCase());
        } else if (analysis.getAnalysisStatus() == null) {
            analysis.setAnalysisStatus("pending");
        }

        if ("completed".equalsIgnoreCase(analysis.getAnalysisStatus())) {
            analysis.setAnalyzedAt(LocalDateTime.now());
        }
        analysis.setUpdatedAt(LocalDateTime.now());

        return CvAnalysisResponse.fromEntity(
                analysisRepository.save(analysis)
        );
    }

    @Transactional(readOnly = true)
    public List<CvAnalysisResponse> getAll(
            Long candidateId,
            Long cvId) {

        getOwnedCv(candidateId, cvId);

        return analysisRepository.findByCv_IdOrderByIdDesc(cvId)
                .stream()
                .map(CvAnalysisResponse::fromEntity)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<CvAnalysisResponse> getByCvId(
            Long candidateId,
            Long cvId) {

        getOwnedCv(candidateId, cvId);

        return analysisRepository.findByCv_Id(cvId)
                .map(CvAnalysisResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public CvAnalysisResponse getById(
            Long candidateId,
            Long cvId,
            Long analysisId) {

        getOwnedCv(candidateId, cvId);

        return CvAnalysisResponse.fromEntity(
                getAnalysis(analysisId, cvId)
        );
    }

    @Transactional
    public CvAnalysisResponse update(
            Long candidateId,
            Long cvId,
            Long analysisId,
            CvAnalysisRequest request) {

        getOwnedCv(candidateId, cvId);

        CvAnalysis analysis = getAnalysis(analysisId, cvId);

        analysis.setParsedData(request.getParsedData());
        if (request.getSummary() != null) {
            analysis.setSummary(request.getSummary());
        }
        analysis.setQualityScore(request.getQualityScore());
        analysis.setSuggestions(normalize(request.getSuggestions()));

        if (request.getAnalysisStatus() != null && !request.getAnalysisStatus().isBlank()) {
            analysis.setAnalysisStatus(request.getAnalysisStatus().trim().toLowerCase());
        }
        if ("completed".equalsIgnoreCase(analysis.getAnalysisStatus()) && analysis.getAnalyzedAt() == null) {
            analysis.setAnalyzedAt(LocalDateTime.now());
        }
        analysis.setUpdatedAt(LocalDateTime.now());

        return CvAnalysisResponse.fromEntity(
                analysisRepository.save(analysis)
        );
    }

    @Transactional
    public void delete(
            Long candidateId,
            Long cvId,
            Long analysisId) {

        getOwnedCv(candidateId, cvId);

        analysisRepository.delete(getAnalysis(analysisId, cvId));
    }

    private Cv getOwnedCv(Long candidateId, Long cvId) {
        if (candidateId == null) {
            return cvRepository.findById(cvId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Không tìm thấy CV"
                    ));
        }
        return cvRepository.findByIdAndCandidate_Id(cvId, candidateId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Không tìm thấy CV thuộc ứng viên này"
                ));
    }

    private CvAnalysis getAnalysis(Long analysisId, Long cvId) {
        return analysisRepository.findByIdAndCv_Id(analysisId, cvId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Không tìm thấy kết quả phân tích của CV này"
                ));
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim();
    }
}
