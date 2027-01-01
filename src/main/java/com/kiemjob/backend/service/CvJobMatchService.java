package com.kiemjob.backend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.ai.util.AiTextSanitizer;
import com.kiemjob.backend.dto.ai.matching.PythonMatchRequest;
import com.kiemjob.backend.dto.ai.matching.PythonMatchResponse;
import com.kiemjob.backend.dto.application.ApplicationAiScoreResponse;
import com.kiemjob.backend.entity.*;
import com.kiemjob.backend.repository.*;
import com.kiemjob.backend.security.CurrentUserService;
import com.kiemjob.backend.service.ai.PythonMatchingClient;
import com.kiemjob.backend.service.cvparser.CvParsingException;
import com.kiemjob.backend.service.cvparser.RuleBasedCvAnalysisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class CvJobMatchService {

    public static final String CURRENT_ALGORITHM_VERSION = "v1.2-explicit-skills";

    private final java.util.concurrent.ConcurrentHashMap<String, Object> matchLocks =
            new java.util.concurrent.ConcurrentHashMap<>();

    private final ApplicationRepository applicationRepository;
    private final CvRepository cvRepository;
    private final JobPostRepository jobPostRepository;
    private final CvJobMatchRepository cvJobMatchRepository;
    private final CvAnalysisRepository cvAnalysisRepository;
    private final JobDetailRepository jobDetailRepository;
    private final JobSkillRepository jobSkillRepository;
    private final JobPostSpecializationRepository jobPostSpecializationRepository;
    private final CurrentUserService currentUserService;
    private final CvOwnershipService cvOwnershipService;
    private final RuleBasedCvAnalysisService ruleBasedCvAnalysisService;
    private final PythonMatchingClient pythonMatchingClient;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;

    public ApplicationAiScoreResponse matchApplication(Long applicationId, boolean forceRefresh) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển #" + applicationId));

        JobPost jobPost = application.getJobPost();
        Cv cv = application.getCv();
        if (jobPost == null || cv == null) {
            return ApplicationAiScoreResponse.builder()
                    .applicationId(applicationId)
                    .status("FAILED")
                    .summary("Thiếu thông tin tin tuyển dụng hoặc CV để đánh giá")
                    .scoredAt(LocalDateTime.now())
                    .cached(false)
                    .build();
        }

        // 1. Kiểm tra phân quyền Recruiter / Admin
        currentUserService.assertCanManageJobPost(jobPost);
        cvOwnershipService.checkCvReadAccess(cv.getId(), null);

        return executeMatch(cv, jobPost, application, applicationId, forceRefresh);
    }

    /**
     * Ứng viên tự kiểm tra độ tương thích giữa CV của mình và một tin tuyển dụng công khai
     * (không yêu cầu đã nộp đơn; tái sử dụng cache bền vững theo (cv_id, job_post_id)).
     */
    public ApplicationAiScoreResponse matchCvForCandidate(Long jobPostId, Long cvId, boolean forceRefresh) {
        JobPost jobPost = jobPostRepository.findById(jobPostId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy tin tuyển dụng #" + jobPostId));

        String rawStatus = jobPost.getStatus() != null ? jobPost.getStatus().toLowerCase(Locale.ROOT) : "";
        if (!List.of("open", "active", "approved").contains(rawStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tin tuyển dụng này hiện không ở trạng thái mở tuyển.");
        }

        cvOwnershipService.checkCvReadAccess(cvId, null);
        Cv cv = cvRepository.findById(cvId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy CV #" + cvId));

        return executeMatch(cv, jobPost, null, null, forceRefresh);
    }

    /**
     * Ứng viên xem lại kết quả phân tích CV-Job đã lưu trước đó (nếu có).
     */
    public ApplicationAiScoreResponse getSavedMatchForCandidate(Long jobPostId, Long cvId) {
        cvOwnershipService.checkCvReadAccess(cvId, null);

        CvJobMatch match = cvJobMatchRepository.findByCv_IdAndJobPost_Id(cvId, jobPostId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "CV này chưa được phân tích với tin tuyển dụng #" + jobPostId));

        Long appId = match.getApplication() != null ? match.getApplication().getId() : null;
        return mapStoredMatchToResponse(match, appId, true);
    }

    private ApplicationAiScoreResponse executeMatch(
            Cv cv,
            JobPost jobPost,
            Application application,
            Long applicationId,
            boolean forceRefresh
    ) {

        // 2. Lấy dữ liệu CV (trích xuất ngoài transaction, che PII)
        String cvText;
        try {
            cvText = ruleBasedCvAnalysisService.extractCvText(cv.getId(), cv);
        } catch (CvParsingException ex) {
            log.warn("CV ID {} không trích xuất được văn bản: {}", cv.getId(), ex.getMessage());
            return ApplicationAiScoreResponse.builder()
                    .applicationId(applicationId)
                    .status("NO_TEXT")
                    .summary(ex.getMessage())
                    .scoredAt(LocalDateTime.now())
                    .cached(false)
                    .build();
        }

        if (cvText == null || cvText.trim().length() < 50) {
            return ApplicationAiScoreResponse.builder()
                    .applicationId(applicationId)
                    .status("NO_TEXT")
                    .summary("Không trích xuất được văn bản từ CV (tối thiểu 50 ký tự).")
                    .scoredAt(LocalDateTime.now())
                    .cached(false)
                    .build();
        }

        String sanitizedCvText = AiTextSanitizer.maskPii(cvText);
        if (sanitizedCvText.length() > 20000) {
            sanitizedCvText = sanitizedCvText.substring(0, 20000);
        }

        // 3. Chuẩn bị dữ liệu Job (strip HTML từ job_details)
        PythonMatchRequest.JobPayload jobPayload = buildJobPayload(jobPost);
        String cvHash = AiTextSanitizer.sha256Hex(sanitizedCvText);
        String jobHash = AiTextSanitizer.sha256Hex(buildJobHashInput(jobPayload));

        Object pairLock = matchLocks.computeIfAbsent(cv.getId() + ":" + jobPost.getId(), k -> new Object());
        synchronized (pairLock) {
            // 4. Kiểm tra Cache bền vững trong PostgreSQL (cv_hash + job_hash + algorithm_version)
            Optional<CvJobMatch> existingOpt = cvJobMatchRepository.findByCv_IdAndJobPost_Id(cv.getId(), jobPost.getId());
            if (!forceRefresh && existingOpt.isPresent()) {
                CvJobMatch existing = existingOpt.get();
                if ("SUCCESS".equalsIgnoreCase(existing.getStatus())
                        && cvHash.equals(existing.getCvHash())
                        && jobHash.equals(existing.getJobHash())
                        && CURRENT_ALGORITHM_VERSION.equals(existing.getAlgorithmVersion())
                        && existing.getResultJson() != null) {
                    log.info("Cache hit PostgreSQL cv_job_matches cho applicationId={}, cvId={}, jobId={}",
                            applicationId, cv.getId(), jobPost.getId());
                    return mapStoredMatchToResponse(existing, applicationId, true);
                }
            }

            // 5. Ghi nhận trạng thái PROCESSING trong transaction ngắn
            CvJobMatch matchRecord = upsertStatus(
                    existingOpt.orElse(null), cv, jobPost, application, cvHash, jobHash, "PROCESSING", null);

            // 6. Tái sử dụng dữ liệu đã phân tích từ cv_analysis nếu có
            PythonMatchRequest.ParsedProfile parsedProfile = loadParsedProfile(cv.getId());

            PythonMatchRequest request = PythonMatchRequest.builder()
                    .cv(PythonMatchRequest.CvPayload.builder()
                            .cvId(cv.getId())
                            .rawText(sanitizedCvText)
                            .parsedProfile(parsedProfile)
                            .build())
                    .job(jobPayload)
                    .build();

            // 7. Gọi Python Service ai-cv-job-matching (ngoài transaction DB)
            try {
                PythonMatchResponse pyRes = pythonMatchingClient.matchCvAndJob(request);
                JsonNode resultNode = objectMapper.valueToTree(pyRes);

                String finalStatus = "insufficient".equalsIgnoreCase(pyRes.getDataSufficiency())
                        ? "INSUFFICIENT_DATA" : "SUCCESS";

                CvJobMatch saved = saveSuccessResult(matchRecord.getId(), pyRes, resultNode, finalStatus);
                return mapStoredMatchToResponse(saved, applicationId, false);
            } catch (Exception ex) {
                String errMsg = ex.getMessage() != null ? ex.getMessage() : "Lỗi dịch vụ Python";
                if (errMsg.length() > 500) {
                    errMsg = errMsg.substring(0, 500);
                }
                upsertStatus(matchRecord, cv, jobPost, application, cvHash, jobHash, "FAILED", errMsg);

                return ApplicationAiScoreResponse.builder()
                        .applicationId(applicationId)
                        .status("FAILED")
                        .summary("Dịch vụ phân tích AI tạm thời không phản hồi (có thể máy chủ Render đang khởi động). Vui lòng thử lại sau.")
                        .scoredAt(LocalDateTime.now())
                        .cached(false)
                        .build();
            }
        }
    }

    public ApplicationAiScoreResponse getSavedMatchForApplication(Long applicationId) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng tuyển #" + applicationId));

        if (application.getJobPost() != null) {
            currentUserService.assertCanManageJobPost(application.getJobPost());
        }

        Long cvId = application.getCv() != null ? application.getCv().getId() : null;
        Long jobId = application.getJobPost() != null ? application.getJobPost().getId() : null;
        if (cvId == null || jobId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Đơn ứng tuyển không hợp lệ");
        }

        CvJobMatch match = cvJobMatchRepository.findByCv_IdAndJobPost_Id(cvId, jobId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Hồ sơ này chưa được phân tích CV-Job"));

        return mapStoredMatchToResponse(match, applicationId, true);
    }

    public Map<Long, CvJobMatch> getMatchesByApplicationIds(Collection<Long> applicationIds) {
        if (applicationIds == null || applicationIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<CvJobMatch> matches = cvJobMatchRepository.findByApplication_IdIn(applicationIds);
        Map<Long, CvJobMatch> map = new HashMap<>();
        for (CvJobMatch m : matches) {
            if (m.getApplication() != null && m.getApplication().getId() != null) {
                map.put(m.getApplication().getId(), m);
            }
        }
        return map;
    }

    private PythonMatchRequest.JobPayload buildJobPayload(JobPost jobPost) {
        List<JobDetail> details = jobDetailRepository.findByJobPost_IdOrderByIdAsc(jobPost.getId());
        StringBuilder descSb = new StringBuilder();
        StringBuilder reqSb = new StringBuilder();
        StringBuilder benSb = new StringBuilder();

        for (JobDetail d : details) {
            String title = d.getTitle() != null ? d.getTitle().toLowerCase() : "";
            String content = AiTextSanitizer.stripHtmlPreservingBreaks(d.getContent());
            if (content.isBlank()) continue;

            if (title.contains("yêu cầu") || title.contains("requirement")) {
                reqSb.append(content).append("\n");
            } else if (title.contains("quyền lợi") || title.contains("benefit") || title.contains("phúc lợi")) {
                benSb.append(content).append("\n");
            } else {
                descSb.append(content).append("\n");
            }
        }

        List<String> dbSkills = new ArrayList<>();
        java.util.Set<String> seenSkills = new java.util.HashSet<>();
        if (jobPost.getRequiredSkills() != null) {
            for (String rs : jobPost.getRequiredSkills()) {
                if (rs != null && !rs.isBlank() && seenSkills.add(rs.trim().toLowerCase(java.util.Locale.ROOT))) {
                    dbSkills.add(rs.trim());
                }
            }
        }
        for (JobSkill js : jobSkillRepository.findByJobPost_IdOrderByIdAsc(jobPost.getId())) {
            if (js.getSkill() != null && js.getSkill().getName() != null) {
                String name = js.getSkill().getName().trim();
                if (!name.isEmpty() && seenSkills.add(name.toLowerCase(java.util.Locale.ROOT))) {
                    dbSkills.add(name);
                }
            }
        }

        List<String> specs = new ArrayList<>();
        for (JobPostSpecialization s : jobPostSpecializationRepository.findByJobPost_IdOrderBySpecialization_NameAsc(jobPost.getId())) {
            if (s.getSpecialization() != null && s.getSpecialization().getName() != null) {
                specs.add(s.getSpecialization().getName());
            }
        }

        return PythonMatchRequest.JobPayload.builder()
                .jobId(jobPost.getId())
                .title(jobPost.getTitle() != null ? jobPost.getTitle().trim() : "Vị trí tuyển dụng")
                .category(jobPost.getCategory() != null ? jobPost.getCategory().getName() : null)
                .specializations(specs)
                .requiredSkillsFromDb(dbSkills)
                .explicitRequiredSkills(dbSkills)
                .educationRequirement(jobPost.getEducationalRequirement())
                .workingMode(jobPost.getWorkingMode())
                .description(descSb.toString().trim())
                .requirements(reqSb.toString().trim())
                .benefits(benSb.toString().trim())
                .build();
    }

    private String buildJobHashInput(PythonMatchRequest.JobPayload job) {
        return String.join("|",
                String.valueOf(job.getTitle()),
                String.valueOf(job.getEducationRequirement()),
                String.join(",", job.getRequiredSkillsFromDb() != null ? job.getRequiredSkillsFromDb() : List.of()),
                String.join(",", job.getSpecializations() != null ? job.getSpecializations() : List.of()),
                String.valueOf(job.getDescription()),
                String.valueOf(job.getRequirements())
        );
    }

    private PythonMatchRequest.ParsedProfile loadParsedProfile(Long cvId) {
        return cvAnalysisRepository.findByCv_Id(cvId)
                .filter(a -> "completed".equalsIgnoreCase(a.getAnalysisStatus()) && a.getParsedData() != null)
                .map(a -> {
                    JsonNode sp = a.getParsedData().path("searchProfile");
                    List<String> skills = new ArrayList<>();
                    if (sp.path("skills").isArray()) {
                        sp.path("skills").forEach(n -> skills.add(n.asText()));
                    }
                    List<String> titles = new ArrayList<>();
                    if (sp.path("jobTitles").isArray()) {
                        sp.path("jobTitles").forEach(n -> titles.add(n.asText()));
                    }
                    Double years = sp.hasNonNull("yearsExperience") ? sp.get("yearsExperience").asDouble() : null;
                    String edu = sp.hasNonNull("educationLevel") ? sp.get("educationLevel").asText() : null;

                    return PythonMatchRequest.ParsedProfile.builder()
                            .skills(skills)
                            .yearsExperience(years)
                            .educationLevel(edu)
                            .jobTitles(titles)
                            .summary(a.getSummary())
                            .build();
                })
                .orElse(null);
    }

    private CvJobMatch upsertStatus(
            CvJobMatch existing,
            Cv cv,
            JobPost jobPost,
            Application application,
            String cvHash,
            String jobHash,
            String status,
            String errorMessage
    ) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        return tx.execute(txStatus -> {
            CvJobMatch entity = existing != null && existing.getId() != null
                    ? cvJobMatchRepository.findById(existing.getId()).orElse(existing)
                    : CvJobMatch.builder().cv(cv).jobPost(jobPost).build();
            if (application != null) {
                entity.setApplication(application);
            }
            entity.setCvHash(cvHash);
            entity.setJobHash(jobHash);
            entity.setAlgorithmVersion(CURRENT_ALGORITHM_VERSION);
            entity.setStatus(status);
            entity.setErrorMessage(errorMessage);
            return cvJobMatchRepository.save(entity);
        });
    }

    private CvJobMatch saveSuccessResult(
            Long matchId,
            PythonMatchResponse pyRes,
            JsonNode resultNode,
            String finalStatus
    ) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        return tx.execute(txStatus -> {
            CvJobMatch entity = cvJobMatchRepository.findById(matchId)
                    .orElseThrow(() -> new IllegalStateException("Không tìm thấy bản ghi CvJobMatch #" + matchId));
            entity.setStatus(finalStatus);
            entity.setOverallScore(toShort(pyRes.getOverallScore()));
            entity.setSkillScore(toShort(pyRes.getSkillScore()));
            entity.setExperienceScore(toShort(pyRes.getExperienceScore()));
            entity.setJobRelevanceScore(toShort(pyRes.getJobRelevanceScore()));
            entity.setTechnologyScore(toShort(pyRes.getTechnologyScore()));
            entity.setEducationScore(toShort(pyRes.getEducationScore()));
            entity.setSupplementarySkillScore(toShort(pyRes.getSupplementarySkillScore()));
            entity.setConfidence(pyRes.getConfidence());
            entity.setResultJson(resultNode);
            entity.setErrorMessage(null);
            return cvJobMatchRepository.save(entity);
        });
    }

    private ApplicationAiScoreResponse mapStoredMatchToResponse(
            CvJobMatch match,
            Long applicationId,
            boolean cached
    ) {
        PythonMatchResponse py = null;
        if (match.getResultJson() != null) {
            try {
                py = objectMapper.treeToValue(match.getResultJson(), PythonMatchResponse.class);
            } catch (Exception e) {
                log.warn("Không thể deserialize result_json cho match #{}: {}", match.getId(), e.getMessage());
            }
        }

        List<Object> strengthsList = new ArrayList<>();
        if (py != null && py.getStrengths() != null) {
            for (String s : py.getStrengths()) {
                strengthsList.add(Map.of("point", s));
            }
        }

        List<Map<String, Object>> matchedList = py != null && py.getMatchedSkills() != null
                ? py.getMatchedSkills() : Collections.emptyList();
        List<Map<String, Object>> missingList = py != null && py.getMissingSkills() != null
                ? py.getMissingSkills() : Collections.emptyList();

        return ApplicationAiScoreResponse.builder()
                .applicationId(applicationId)
                .status(match.getStatus())
                .overallScore(toInteger(match.getOverallScore()))
                .skillScore(toInteger(match.getSkillScore()))
                .experienceScore(toInteger(match.getExperienceScore()))
                .jobRelevanceScore(toInteger(match.getJobRelevanceScore()))
                .technologyScore(toInteger(match.getTechnologyScore()))
                .educationScore(toInteger(match.getEducationScore()))
                .supplementarySkillScore(toInteger(match.getSupplementarySkillScore()))
                .dataSufficiency(py != null ? py.getDataSufficiency() : null)
                .confidence(match.getConfidence())
                .confidenceDetail(py != null ? py.getConfidenceDetail() : null)
                .matchedSkills(new ArrayList<>(matchedList))
                .missingSkills(missingList)
                .requiredSkills(py != null ? py.getRequiredSkills() : Collections.emptyList())
                .preferredSkills(py != null ? py.getPreferredSkills() : Collections.emptyList())
                .experienceEvaluation(py != null ? py.getExperienceEvaluation() : null)
                .educationEvaluation(py != null ? py.getEducationEvaluation() : null)
                .strengths(strengthsList.stream().map(o -> objectMapper.convertValue(o, new TypeReference<Map<String, Object>>() {})).toList())
                .structuredStrengths(py != null && py.getStructuredStrengths() != null ? py.getStructuredStrengths() : Collections.emptyList())
                .missingRequirements(py != null && py.getMissingRequirements() != null ? py.getMissingRequirements() : Collections.emptyList())
                .recommendation(py != null ? py.getRecommendation() : null)
                .gaps(py != null && py.getWeaknesses() != null ? py.getWeaknesses() : Collections.emptyList())
                .recommendations(py != null && py.getRecommendations() != null ? py.getRecommendations() : Collections.emptyList())
                .evidenceFromCv(py != null && py.getEvidenceFromCv() != null ? py.getEvidenceFromCv() : Collections.emptyList())
                .summary(py != null ? py.getAnalysisSummary() : match.getErrorMessage())
                .model("python-nlp-tfidf")
                .promptVersion(match.getAlgorithmVersion())
                .scoredAt(match.getUpdatedAt())
                .cached(cached)
                .build();
    }

    private Short toShort(Integer val) {
        return val != null ? val.shortValue() : null;
    }

    private Integer toInteger(Short val) {
        return val != null ? val.intValue() : null;
    }
}
