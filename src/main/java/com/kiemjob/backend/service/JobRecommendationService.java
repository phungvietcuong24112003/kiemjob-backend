package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.kiemjob.backend.dto.job.JobAddressResponse;
import com.kiemjob.backend.dto.recommendation.RecommendedJobResponse;
import com.kiemjob.backend.entity.Application;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.CandidateJobInteraction;
import com.kiemjob.backend.entity.Cv;
import com.kiemjob.backend.entity.CvAnalysis;
import com.kiemjob.backend.entity.JobAddress;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.entity.JobSkill;
import com.kiemjob.backend.repository.ApplicationRepository;
import com.kiemjob.backend.repository.CandidateJobInteractionRepository;
import com.kiemjob.backend.repository.CandidateRepository;
import com.kiemjob.backend.repository.CvAnalysisRepository;
import com.kiemjob.backend.repository.CvRepository;
import com.kiemjob.backend.repository.JobAddressRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.JobSkillRepository;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobRecommendationService {

    private static final int POOL_SIZE = 200;
    private static final Pattern DIACRITICS_PATTERN = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

    private final JobPostRepository jobPostRepository;
    private final JobAddressRepository jobAddressRepository;
    private final JobSkillRepository jobSkillRepository;
    private final CandidateRepository candidateRepository;
    private final CandidateJobInteractionRepository interactionRepository;
    private final ApplicationRepository applicationRepository;
    private final CvRepository cvRepository;
    private final CvAnalysisRepository cvAnalysisRepository;

    public Page<RecommendedJobResponse> getRecommendedJobs(Long accountId, Pageable pageable) {
        Candidate candidate = null;
        if (accountId != null) {
            candidate = candidateRepository.findByAccountId(accountId).orElse(null);
        }

        // 1. Xây dựng Hồ sơ nhu cầu & sở thích ứng viên (CandidateInterestProfile)
        CandidateInterestProfile profile = buildInterestProfile(candidate);

        // 2. Lấy danh sách công việc đang tuyển dụng (status = 'open', company 'approved', chưa hết hạn)
        List<JobPost> candidateJobs = jobPostRepository.findOpenJobsForRecommendation(PageRequest.of(0, POOL_SIZE));

        // 3. Lọc bỏ các công việc ứng viên ĐÃ nộp hồ sơ
        if (!profile.getAppliedJobIds().isEmpty()) {
            candidateJobs = candidateJobs.stream()
                    .filter(j -> !profile.getAppliedJobIds().contains(j.getId()))
                    .toList();
        }

        if (candidateJobs.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        // 4. Batch query địa chỉ và kỹ năng để tránh N+1 queries
        List<Long> postIds = candidateJobs.stream().map(JobPost::getId).toList();
        Map<Long, List<JobAddressResponse>> addressesByPostId = fetchAddressesByPostId(postIds);
        Map<Long, List<String>> skillsByPostId = fetchSkillsByPostId(postIds);

        // 5. Chấm điểm từng công việc theo thang điểm 0 - 100
        List<ScoredJob> scoredJobs = new ArrayList<>();
        boolean isColdStart = profile.isColdStart();

        for (JobPost job : candidateJobs) {
            List<JobAddressResponse> addresses = addressesByPostId.getOrDefault(job.getId(), List.of());
            List<String> skills = skillsByPostId.getOrDefault(job.getId(), List.of());

            ScoredJob scored = scoreJob(job, addresses, skills, profile, isColdStart);
            scoredJobs.add(scored);
        }

        // 6. Sắp xếp theo: Điểm tương thích giảm dần -> Tin nổi bật -> Ngày đăng mới nhất
        scoredJobs.sort((a, b) -> {
            int scoreCmp = Integer.compare(b.score, a.score);
            if (scoreCmp != 0) return scoreCmp;
            int featCmp = Boolean.compare(
                    Boolean.TRUE.equals(b.job.getIsFeatured()),
                    Boolean.TRUE.equals(a.job.getIsFeatured())
            );
            if (featCmp != 0) return featCmp;
            LocalDateTime bPosted = b.job.getPostedAt() != null ? b.job.getPostedAt() : LocalDateTime.MIN;
            LocalDateTime aPosted = a.job.getPostedAt() != null ? a.job.getPostedAt() : LocalDateTime.MIN;
            return bPosted.compareTo(aPosted);
        });

        // 7. Phân trang
        int totalElements = scoredJobs.size();
        int fromIndex = (int) pageable.getOffset();
        if (fromIndex >= totalElements) {
            return new PageImpl<>(List.of(), pageable, totalElements);
        }
        int toIndex = Math.min(fromIndex + pageable.getPageSize(), totalElements);
        List<ScoredJob> pagedSlice = scoredJobs.subList(fromIndex, toIndex);

        List<RecommendedJobResponse> content = pagedSlice.stream().map(sj -> {
            List<JobAddressResponse> addresses = addressesByPostId.getOrDefault(sj.job.getId(), List.of());
            List<String> skills = skillsByPostId.getOrDefault(sj.job.getId(), List.of());
            return RecommendedJobResponse.fromEntity(sj.job, addresses, sj.score, sj.reasons, skills);
        }).toList();

        return new PageImpl<>(content, pageable, totalElements);
    }

    private CandidateInterestProfile buildInterestProfile(Candidate candidate) {
        CandidateInterestProfile profile = new CandidateInterestProfile();

        if (candidate == null) {
            return profile; // Khách vãng lai -> Cold start
        }

        profile.setCandidateId(candidate.getId());
        profile.setProvinceId(candidate.getProvinceId());

        // A. Danh sách công việc đã ứng tuyển
        List<Application> applications = applicationRepository
                .findByCv_Candidate_IdOrderByAppliedAtDesc(candidate.getId());
        Set<Long> appliedIds = applications.stream()
                .map(a -> a.getJobPost().getId())
                .collect(Collectors.toSet());
        profile.setAppliedJobIds(appliedIds);

        // B. Nguồn 1: Hồ sơ CV phân tích AI mới nhất
        List<Cv> cvs = cvRepository.findByCandidate_IdOrderByIdDesc(candidate.getId());
        for (Cv cv : cvs) {
            Optional<CvAnalysis> analysisOpt = cvAnalysisRepository.findByCv_Id(cv.getId());
            if (analysisOpt.isPresent()) {
                CvAnalysis analysis = analysisOpt.get();
                if ("completed".equalsIgnoreCase(analysis.getAnalysisStatus()) && analysis.getParsedData() != null) {
                    JsonNode searchProfile = analysis.getParsedData().path("searchProfile");

                    // Chức danh công việc mục tiêu
                    JsonNode jobTitles = searchProfile.path("jobTitles");
                    if (jobTitles.isArray()) {
                        for (JsonNode t : jobTitles) {
                            if (!t.asText().isBlank()) {
                                profile.getTargetTitles().add(t.asText().trim());
                            }
                        }
                    }

                    // Kỹ năng chuyên môn
                    JsonNode skills = searchProfile.path("skills");
                    if (skills.isArray()) {
                        for (JsonNode s : skills) {
                            if (!s.asText().isBlank()) {
                                profile.getSkills().add(s.asText().trim());
                            }
                        }
                    }

                    // Cấp bậc
                    String seniority = searchProfile.path("seniority").asText();
                    if (seniority != null && !seniority.isBlank()) {
                        profile.setSeniority(seniority.trim().toLowerCase());
                    }

                    // Ngành nghề
                    String industry = searchProfile.path("industry").asText();
                    if (industry != null && !industry.isBlank()) {
                        profile.setIndustry(industry.trim());
                    }

                    profile.setHasCvData(true);
                    break; // Lấy kết quả phân tích CV mới nhất
                }
            }
        }

        // Bổ sung headline của Candidate nếu có
        if (candidate.getHeadline() != null && !candidate.getHeadline().isBlank()) {
            profile.getTargetTitles().add(candidate.getHeadline().trim());
        }

        // C. Nguồn 2: Tối đa 50 hành vi tương tác gần nhất
        List<CandidateJobInteraction> interactions = interactionRepository
                .findTop50ByCandidate_IdOrderByCreatedAtDesc(candidate.getId());

        LocalDateTime now = LocalDateTime.now();
        for (CandidateJobInteraction inter : interactions) {
            JobPost post = inter.getJobPost();
            if (post == null) continue;

            // Hệ số suy giảm theo thời gian: w = 1 / (1 + 0.05 * days_ago)
            long daysAgo = Math.max(0, ChronoUnit.DAYS.between(inter.getCreatedAt(), now));
            double decay = 1.0 / (1.0 + 0.05 * daysAgo);

            double basePoints = switch (inter.getActionType().toUpperCase()) {
                case "APPLY" -> 6.0;
                case "SAVE" -> 4.0;
                case "SEARCH_CLICK" -> 2.0;
                default -> 1.0; // VIEW
            };
            double points = basePoints * decay;

            // Cộng dồn trọng số ngành nghề
            if (post.getCategory() != null) {
                profile.getCategoryWeights().merge(post.getCategory().getId(), points, Double::sum);
            }

            // Cộng dồn hình thức làm việc
            if (post.getWorkingMode() != null) {
                profile.getWorkingModeWeights().merge(post.getWorkingMode().toLowerCase(), points, Double::sum);
            }

            // Ghi nhận các từ khóa chức danh ứng viên hay xem
            if (post.getTitle() != null) {
                profile.getInteractedTitles().add(post.getTitle());
            }

            profile.setHasInteractionData(true);
        }

        return profile;
    }

    private ScoredJob scoreJob(
            JobPost job,
            List<JobAddressResponse> addresses,
            List<String> jobSkills,
            CandidateInterestProfile profile,
            boolean isColdStart
    ) {
        List<String> reasons = new ArrayList<>();

        if (isColdStart) {
            // Trường hợp người dùng mới hoặc khách: Cold Start
            int score = 75;
            if (Boolean.TRUE.equals(job.getIsFeatured())) {
                score += 15; // 90
                reasons.add("Việc làm nổi bật được nhiều ứng viên quan tâm");
            } else {
                reasons.add("Việc làm mới đăng tuyển đang mở nhận hồ sơ");
            }

            // Khớp địa điểm nếu ứng viên có tỉnh/thành
            if (profile.getProvinceId() != null && hasMatchingProvince(addresses, profile.getProvinceId())) {
                score += 5;
                reasons.add("Địa điểm làm việc phù hợp với khu vực của bạn");
            } else if ("remote".equalsIgnoreCase(job.getWorkingMode())) {
                reasons.add("Hình thức làm việc từ xa (Remote)");
            }

            return new ScoredJob(job, Math.min(score, 95), reasons);
        }

        // ==========================================
        // TÍNH ĐIỂM CHI TIẾT (0 - 100 ĐIỂM)
        // ==========================================
        double totalScore = 0.0;

        // 1. Phù hợp Chức danh & Ngành nghề (Tối đa 40 điểm)
        double titleScore = 0.0;
        Long jobCategoryId = job.getCategory() != null ? job.getCategory().getId() : null;

        // A. Ngành nghề (Tối đa 15 điểm)
        if (jobCategoryId != null && profile.getCategoryWeights().containsKey(jobCategoryId)) {
            double catWeight = profile.getCategoryWeights().get(jobCategoryId);
            titleScore += Math.min(15.0, 8.0 + catWeight * 1.5);
            reasons.add("Đúng nhóm ngành nghề bạn thường xuyên quan tâm");
        } else if (profile.getIndustry() != null && job.getCategory() != null
                && containsIgnoreCaseNormalized(job.getCategory().getName(), profile.getIndustry())) {
            titleScore += 12.0;
            reasons.add("Phù hợp với chuyên ngành trong CV của bạn");
        }

        // B. Khớp từ khóa chức danh (Tối đa 25 điểm)
        String jobTitleNorm = normalizeText(job.getTitle());
        double bestTitleMatch = 0.0;
        String matchedTitleName = null;

        // So khớp với Target Titles trong CV
        for (String targetTitle : profile.getTargetTitles()) {
            double match = calculateKeywordOverlap(jobTitleNorm, normalizeText(targetTitle));
            if (match > bestTitleMatch) {
                bestTitleMatch = match;
                matchedTitleName = targetTitle;
            }
        }

        // So khớp với chức danh từ lịch sử tương tác
        for (String interactedTitle : profile.getInteractedTitles()) {
            double match = calculateKeywordOverlap(jobTitleNorm, normalizeText(interactedTitle)) * 0.9;
            if (match > bestTitleMatch) {
                bestTitleMatch = match;
            }
        }

        double tokenScore = Math.min(25.0, bestTitleMatch * 25.0);
        titleScore += tokenScore;
        if (tokenScore >= 12.0 && matchedTitleName != null) {
            reasons.add("Phù hợp với vị trí " + matchedTitleName + " của bạn");
        }
        totalScore += Math.min(40.0, titleScore);

        // 2. Phù hợp Kỹ năng (Tối đa 25 điểm)
        double skillScore = 0.0;
        List<String> matchedSkills = new ArrayList<>();
        if (!jobSkills.isEmpty() && !profile.getSkills().isEmpty()) {
            Set<String> candidateSkillsNorm = profile.getSkills().stream()
                    .map(this::normalizeText)
                    .collect(Collectors.toSet());

            for (String js : jobSkills) {
                String jsNorm = normalizeText(js);
                for (String csNorm : candidateSkillsNorm) {
                    if (jsNorm.contains(csNorm) || csNorm.contains(jsNorm)) {
                        matchedSkills.add(js);
                        break;
                    }
                }
            }

            if (!matchedSkills.isEmpty()) {
                double matchRatio = (double) matchedSkills.size() / Math.max(1, jobSkills.size());
                skillScore = Math.min(25.0, 10.0 + matchRatio * 15.0);
                reasons.add("Khớp các kỹ năng: " + matchedSkills.stream().limit(3).collect(Collectors.joining(", ")));
            } else {
                skillScore = 5.0; // Điểm cơ bản
            }
        } else {
            // Không có tag kỹ năng, cho điểm cơ sở
            skillScore = profile.isHasCvData() ? 10.0 : 8.0;
        }
        totalScore += skillScore;

        // 3. Phù hợp Địa điểm (Tối đa 15 điểm)
        double locationScore = 0.0;
        if ("remote".equalsIgnoreCase(job.getWorkingMode())) {
            locationScore = 15.0;
            reasons.add("Hình thức làm việc từ xa (Remote)");
        } else if (profile.getProvinceId() != null && hasMatchingProvince(addresses, profile.getProvinceId())) {
            locationScore = 15.0;
            reasons.add("Địa điểm làm việc phù hợp với khu vực của bạn");
        } else {
            locationScore = 6.0;
        }
        totalScore += locationScore;

        // 4. Phù hợp Cấp bậc & Kinh nghiệm (Tối đa 10 điểm)
        double levelScore = 6.0;
        if (profile.getSeniority() != null && !profile.getSeniority().isBlank()) {
            if (jobTitleNorm.contains(profile.getSeniority())) {
                levelScore = 10.0;
                reasons.add("Cấp bậc phù hợp với kinh nghiệm của bạn");
            }
        }
        totalScore += levelScore;

        // 5. Phù hợp Hình thức làm việc (Tối đa 10 điểm)
        double modeScore = 6.0;
        if (job.getWorkingMode() != null && profile.getWorkingModeWeights().containsKey(job.getWorkingMode().toLowerCase())) {
            modeScore = 10.0;
        }
        totalScore += modeScore;

        // 6. Điểm cộng ưu tiên cho tin nổi bật (Featured Boost: +5 điểm)
        if (Boolean.TRUE.equals(job.getIsFeatured())) {
            totalScore += 5.0;
            reasons.add("Tin tuyển dụng nổi bật");
        }

        // Đảm bảo điểm nằm trong khoảng 45 - 98
        int finalScore = (int) Math.round(totalScore);
        finalScore = Math.max(45, Math.min(98, finalScore));

        // Nếu danh sách lý do đang trống, thêm lý do mặc định
        if (reasons.isEmpty()) {
            reasons.add("Công việc phù hợp với xu hướng tuyển dụng hiện tại");
        }

        return new ScoredJob(job, finalScore, reasons);
    }

    private boolean hasMatchingProvince(List<JobAddressResponse> addresses, Long targetProvinceId) {
        if (targetProvinceId == null || addresses == null) return false;
        return addresses.stream().anyMatch(a -> targetProvinceId.equals(a.getProvinceId()));
    }

    private Map<Long, List<JobAddressResponse>> fetchAddressesByPostId(List<Long> postIds) {
        List<JobAddress> allAddresses = jobAddressRepository.findByJobPost_IdIn(postIds);
        return allAddresses.stream().map(ja -> JobAddressResponse.builder()
                .id(ja.getId())
                .jobPostId(ja.getJobPost() != null ? ja.getJobPost().getId() : null)
                .provinceId(ja.getProvince() != null ? ja.getProvince().getId() : null)
                .provinceName(ja.getProvince() != null ? ja.getProvince().getName() : null)
                .addressDetail(ja.getAddressDetail())
                .build()
        ).collect(Collectors.groupingBy(JobAddressResponse::getJobPostId));
    }

    private Map<Long, List<String>> fetchSkillsByPostId(List<Long> postIds) {
        List<JobSkill> allJobSkills = jobSkillRepository.findByJobPost_IdIn(postIds);
        return allJobSkills.stream()
                .filter(js -> js.getJobPost() != null && js.getSkill() != null)
                .collect(Collectors.groupingBy(
                        js -> js.getJobPost().getId(),
                        Collectors.mapping(js -> js.getSkill().getName(), Collectors.toList())
                ));
    }

    private double calculateKeywordOverlap(String s1, String s2) {
        if (s1 == null || s2 == null || s1.isBlank() || s2.isBlank()) return 0.0;
        if (s1.contains(s2) || s2.contains(s1)) return 1.0;

        Set<String> words1 = Arrays.stream(s1.split("\\s+")).filter(w -> w.length() > 1).collect(Collectors.toSet());
        Set<String> words2 = Arrays.stream(s2.split("\\s+")).filter(w -> w.length() > 1).collect(Collectors.toSet());
        if (words1.isEmpty() || words2.isEmpty()) return 0.0;

        Set<String> intersection = new HashSet<>(words1);
        intersection.retainAll(words2);

        if (intersection.isEmpty()) return 0.0;
        return (double) intersection.size() / Math.min(words1.size(), words2.size());
    }

    private String normalizeText(String input) {
        if (input == null) return "";
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFD);
        normalized = DIACRITICS_PATTERN.matcher(normalized).replaceAll("");
        return normalized.toLowerCase(Locale.ROOT).replace("đ", "d").trim();
    }

    private boolean containsIgnoreCaseNormalized(String source, String target) {
        if (source == null || target == null) return false;
        return normalizeText(source).contains(normalizeText(target));
    }

    @Getter
    @Setter
    public static class CandidateInterestProfile {
        private Long candidateId;
        private Long provinceId;
        private String seniority;
        private String industry;
        private boolean hasCvData = false;
        private boolean hasInteractionData = false;

        private Set<String> targetTitles = new HashSet<>();
        private Set<String> skills = new HashSet<>();
        private Set<String> interactedTitles = new HashSet<>();
        private Set<Long> appliedJobIds = new HashSet<>();

        private Map<Long, Double> categoryWeights = new HashMap<>();
        private Map<String, Double> workingModeWeights = new HashMap<>();

        public boolean isColdStart() {
            return !hasCvData && !hasInteractionData;
        }
    }

    @Getter
    @Setter
    @RequiredArgsConstructor
    private static class ScoredJob {
        private final JobPost job;
        private final int score;
        private final List<String> reasons;
    }
}
