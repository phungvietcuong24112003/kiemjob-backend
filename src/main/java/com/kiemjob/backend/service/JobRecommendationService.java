package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.job.JobAddressResponse;
import com.kiemjob.backend.dto.recommendation.RecommendedJobResponse;
import com.kiemjob.backend.entity.Application;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.CandidateJobInteraction;
import com.kiemjob.backend.entity.CandidateSearchHistory;
import com.kiemjob.backend.entity.JobAddress;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.entity.JobSkill;
import com.kiemjob.backend.repository.ApplicationRepository;
import com.kiemjob.backend.repository.CandidateJobInteractionRepository;
import com.kiemjob.backend.repository.CandidateRepository;
import com.kiemjob.backend.repository.CandidateSearchHistoryRepository;
import com.kiemjob.backend.repository.JobAddressRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.JobSkillRepository;
import com.kiemjob.backend.service.redis.RedisService;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobRecommendationService {

    public record CachedRecommendationPage(
            List<RecommendedJobResponse> content,
            long totalElements,
            int pageNumber,
            int pageSize
    ) implements java.io.Serializable {}

    private static final int POOL_SIZE = 200;
    private static final Pattern DIACRITICS_PATTERN = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Autowired(required = false)
    private RedisService redisService;

    @Autowired(required = false)
    private CandidateSearchHistoryRepository searchHistoryRepository;

    private final JobPostRepository jobPostRepository;
    private final JobAddressRepository jobAddressRepository;
    private final JobSkillRepository jobSkillRepository;
    private final CandidateRepository candidateRepository;
    private final CandidateJobInteractionRepository interactionRepository;
    private final ApplicationRepository applicationRepository;

    public Page<RecommendedJobResponse> getRecommendedJobs(Long accountId, Pageable pageable) {
        // Khách chưa đăng nhập: không hiển thị gợi ý cá nhân hóa
        if (accountId == null) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        String cacheKey = "rec:jobs:" + accountId + ":p" + pageable.getPageNumber() + ":s" + pageable.getPageSize();
        if (redisService != null) {
            try {
                Object cachedObj = redisService.get(cacheKey);
                if (cachedObj instanceof Map<?, ?> mapData) {
                    CachedRecommendationPage cached = objectMapper.convertValue(mapData, CachedRecommendationPage.class);
                    return new PageImpl<>(cached.content(), pageable, cached.totalElements());
                } else if (cachedObj instanceof CachedRecommendationPage cached) {
                    return new PageImpl<>(cached.content(), pageable, cached.totalElements());
                }
            } catch (Exception e) {
                log.warn("[JobRecommendationService] Lỗi đọc cache recommendations '{}': {}", cacheKey, e.getMessage());
            }
        }

        Candidate candidate = candidateRepository.findByAccountId(accountId).orElse(null);
        if (candidate == null) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        // 1. Xây dựng Hồ sơ hành vi quan tâm của ứng viên (thuần hành vi, không dựa trên CV)
        CandidateInterestProfile profile = buildInterestProfile(candidate);
        if (!profile.hasBehaviorData()) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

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

        // 5. Chấm điểm từng công việc theo hành vi (0 - 100 điểm)
        List<ScoredJob> scoredJobs = new ArrayList<>();
        for (JobPost job : candidateJobs) {
            List<JobAddressResponse> addresses = addressesByPostId.getOrDefault(job.getId(), List.of());
            List<String> skills = skillsByPostId.getOrDefault(job.getId(), List.of());
            scoredJobs.add(scoreJob(job, addresses, skills, profile));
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

        Page<RecommendedJobResponse> resultPage = new PageImpl<>(content, pageable, totalElements);
        if (redisService != null) {
            try {
                redisService.set(
                        cacheKey,
                        new CachedRecommendationPage(content, totalElements, pageable.getPageNumber(), pageable.getPageSize()),
                        10,
                        TimeUnit.MINUTES
                );
            } catch (Exception e) {
                log.warn("[JobRecommendationService] Lỗi ghi cache recommendations '{}': {}", cacheKey, e.getMessage());
            }
        }
        return resultPage;
    }

    private CandidateInterestProfile buildInterestProfile(Candidate candidate) {
        CandidateInterestProfile profile = new CandidateInterestProfile();
        profile.setCandidateId(candidate.getId());
        profile.setProvinceId(candidate.getProvinceId());

        // A. Danh sách công việc đã ứng tuyển (để loại trừ khỏi gợi ý)
        List<Application> applications = applicationRepository
                .findByCv_Candidate_IdOrderByAppliedAtDesc(candidate.getId());
        Set<Long> appliedIds = applications.stream()
                .filter(a -> a.getJobPost() != null)
                .map(a -> a.getJobPost().getId())
                .collect(Collectors.toSet());
        profile.setAppliedJobIds(appliedIds);

        // B. Hành vi tương tác tin tuyển dụng gần nhất (tối đa 50)
        List<CandidateJobInteraction> interactions = interactionRepository
                .findTop50ByCandidate_IdOrderByCreatedAtDesc(candidate.getId());

        LocalDateTime now = LocalDateTime.now();
        List<Long> interactedJobIds = new ArrayList<>();
        for (CandidateJobInteraction inter : interactions) {
            JobPost post = inter.getJobPost();
            if (post == null) continue;

            interactedJobIds.add(post.getId());
            long daysAgo = Math.max(0, ChronoUnit.DAYS.between(inter.getCreatedAt(), now));
            double decay = 1.0 / (1.0 + 0.05 * daysAgo);

            double basePoints = switch (inter.getActionType().toUpperCase()) {
                case "APPLY" -> 6.0;
                case "SAVE" -> 4.0;
                case "SEARCH_CLICK" -> 2.0;
                default -> 1.0; // VIEW
            };
            double points = basePoints * decay;

            if (post.getCategory() != null) {
                profile.getCategoryWeights().merge(post.getCategory().getId(), points, Double::sum);
            }

            if (post.getWorkingMode() != null) {
                profile.getWorkingModeWeights().merge(post.getWorkingMode().toLowerCase(), points, Double::sum);
            }

            if (post.getTitle() != null && !post.getTitle().isBlank()) {
                profile.getInteractedTitles().add(post.getTitle());
            }

            if (post.getRequiredSkills() != null) {
                for (String s : post.getRequiredSkills()) {
                    if (s != null && !s.isBlank()) {
                        profile.getBehaviorSkills().add(s.trim());
                    }
                }
            }

            profile.setHasInteractionData(true);
        }

        // Bổ sung kỹ năng từ bảng job_skills của các tin đã tương tác
        if (!interactedJobIds.isEmpty()) {
            Map<Long, List<String>> interactedSkillsMap = fetchSkillsByPostId(interactedJobIds);
            interactedSkillsMap.values().forEach(list -> {
                for (String skillName : list) {
                    if (skillName != null && !skillName.isBlank()) {
                        profile.getBehaviorSkills().add(skillName.trim());
                    }
                }
            });
        }

        // C. Lịch sử từ khóa tìm kiếm gần đây của ứng viên
        if (searchHistoryRepository != null) {
            List<CandidateSearchHistory> searchHistories = searchHistoryRepository
                    .findTop5ByCandidate_IdOrderBySearchedAtDesc(candidate.getId());
            for (CandidateSearchHistory sh : searchHistories) {
                if (sh.getKeyword() != null && !sh.getKeyword().isBlank()) {
                    profile.getSearchKeywords().add(sh.getKeyword().trim());
                    profile.setHasSearchHistory(true);
                }
            }
        }

        return profile;
    }

    private ScoredJob scoreJob(
            JobPost job,
            List<JobAddressResponse> addresses,
            List<String> jobSkills,
            CandidateInterestProfile profile
    ) {
        List<String> reasons = new ArrayList<>();
        double totalScore = 0.0;

        // 1. Nhóm ngành nghề đã quan tâm (Tối đa 30 điểm)
        Long jobCategoryId = job.getCategory() != null ? job.getCategory().getId() : null;
        if (jobCategoryId != null && profile.getCategoryWeights().containsKey(jobCategoryId)) {
            double catWeight = profile.getCategoryWeights().get(jobCategoryId);
            totalScore += Math.min(30.0, 14.0 + catWeight * 2.5);
            reasons.add("Đúng nhóm ngành nghề bạn thường xuyên quan tâm");
        } else {
            totalScore += 6.0;
        }

        // 2. Khớp từ khóa tìm kiếm gần đây & tiêu đề tin đã xem/tương tác (Tối đa 35 điểm)
        String jobTitleNorm = normalizeText(job.getTitle());
        double bestSearchMatch = 0.0;
        String matchedKeyword = null;
        for (String kw : profile.getSearchKeywords()) {
            double match = calculateKeywordOverlap(jobTitleNorm, normalizeText(kw));
            if (match > bestSearchMatch) {
                bestSearchMatch = match;
                matchedKeyword = kw;
            }
        }

        double bestInteractedTitleMatch = 0.0;
        for (String interactedTitle : profile.getInteractedTitles()) {
            double match = calculateKeywordOverlap(jobTitleNorm, normalizeText(interactedTitle));
            if (match > bestInteractedTitleMatch) {
                bestInteractedTitleMatch = match;
            }
        }

        double bestTextMatch = Math.max(bestSearchMatch, bestInteractedTitleMatch * 0.9);
        double titleScore = Math.min(35.0, 8.0 + bestTextMatch * 27.0);
        totalScore += titleScore;

        if (bestSearchMatch >= 0.45 && matchedKeyword != null) {
            reasons.add("Phù hợp với từ khóa bạn vừa tìm: \"" + matchedKeyword + "\"");
        } else if (bestInteractedTitleMatch >= 0.45) {
            reasons.add("Tương đồng với các vị trí bạn đã xem gần đây");
        }

        // 3. Kỹ năng xuất hiện trong các tin bạn đã tương tác (Tối đa 20 điểm)
        List<String> candidateJobSkills = !jobSkills.isEmpty()
                ? jobSkills
                : (job.getRequiredSkills() != null ? job.getRequiredSkills() : List.of());

        if (!candidateJobSkills.isEmpty() && !profile.getBehaviorSkills().isEmpty()) {
            Set<String> behaviorSkillsNorm = profile.getBehaviorSkills().stream()
                    .map(this::normalizeText)
                    .collect(Collectors.toSet());

            List<String> matchedSkills = new ArrayList<>();
            for (String js : candidateJobSkills) {
                String jsNorm = normalizeText(js);
                for (String bsNorm : behaviorSkillsNorm) {
                    if (jsNorm.contains(bsNorm) || bsNorm.contains(jsNorm)) {
                        matchedSkills.add(js);
                        break;
                    }
                }
            }

            if (!matchedSkills.isEmpty()) {
                double ratio = (double) matchedSkills.size() / Math.max(1, candidateJobSkills.size());
                totalScore += Math.min(20.0, 10.0 + ratio * 10.0);
                reasons.add("Có kỹ năng bạn quan tâm: " + matchedSkills.stream().limit(3).collect(Collectors.joining(", ")));
            } else {
                totalScore += 5.0;
            }
        } else {
            totalScore += 8.0;
        }

        // 4. Địa điểm & Hình thức làm việc (Tối đa 10 điểm)
        if (job.getWorkingMode() != null && profile.getWorkingModeWeights().containsKey(job.getWorkingMode().toLowerCase())) {
            totalScore += 10.0;
            if ("remote".equalsIgnoreCase(job.getWorkingMode())) {
                reasons.add("Hình thức làm việc từ xa (Remote)");
            }
        } else if (profile.getProvinceId() != null && hasMatchingProvince(addresses, profile.getProvinceId())) {
            totalScore += 9.0;
            reasons.add("Địa điểm làm việc phù hợp với khu vực của bạn");
        } else {
            totalScore += 5.0;
        }

        // 5. Điểm cộng ưu tiên cho tin nổi bật (+5 điểm)
        if (Boolean.TRUE.equals(job.getIsFeatured())) {
            totalScore += 5.0;
            reasons.add("Tin tuyển dụng nổi bật");
        }

        int finalScore = (int) Math.round(totalScore);
        finalScore = Math.max(45, Math.min(98, finalScore));

        if (reasons.isEmpty()) {
            reasons.add("Dựa trên hoạt động tìm kiếm và xem tin gần đây của bạn");
        }

        return new ScoredJob(job, finalScore, reasons);
    }

    private boolean hasMatchingProvince(List<JobAddressResponse> addresses, Long targetProvinceId) {
        if (targetProvinceId == null || addresses == null) return false;
        return addresses.stream().anyMatch(a -> targetProvinceId.equals(a.getProvinceId()));
    }

    private Map<Long, List<JobAddressResponse>> fetchAddressesByPostId(List<Long> postIds) {
        if (postIds == null || postIds.isEmpty()) return Map.of();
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
        if (postIds == null || postIds.isEmpty()) return Map.of();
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

    @Getter
    @Setter
    public static class CandidateInterestProfile {
        private Long candidateId;
        private Long provinceId;
        private boolean hasInteractionData = false;
        private boolean hasSearchHistory = false;

        private Set<String> searchKeywords = new LinkedHashSet<>();
        private Set<String> behaviorSkills = new HashSet<>();
        private Set<String> interactedTitles = new HashSet<>();
        private Set<Long> appliedJobIds = new HashSet<>();

        private Map<Long, Double> categoryWeights = new HashMap<>();
        private Map<String, Double> workingModeWeights = new HashMap<>();

        public boolean hasBehaviorData() {
            return hasInteractionData || hasSearchHistory;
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
