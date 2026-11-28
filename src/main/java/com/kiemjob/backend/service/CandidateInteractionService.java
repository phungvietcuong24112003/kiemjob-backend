package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.recommendation.InteractionRequest;
import com.kiemjob.backend.dto.recommendation.InteractionResponse;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.CandidateJobInteraction;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.repository.CandidateJobInteractionRepository;
import com.kiemjob.backend.repository.CandidateRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.service.redis.RedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class CandidateInteractionService {

    public static final int MAX_INTERACTION_HISTORY = 50;
    private static final int DEDUP_WINDOW_MINUTES = 30;

    private final CandidateJobInteractionRepository interactionRepository;
    private final CandidateRepository candidateRepository;
    private final JobPostRepository jobPostRepository;

    @Autowired(required = false)
    private RedisService redisService;

    public InteractionResponse recordInteraction(Long accountId, InteractionRequest request) {
        Candidate candidate = candidateRepository.findByAccountId(accountId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng viên của tài khoản này"));

        JobPost jobPost = jobPostRepository.findById(request.getJobId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy tin tuyển dụng"));

        doRecord(candidate, jobPost, request.getActionType());
        evictRecommendationCache(accountId);
        return new InteractionResponse(true, "Đã ghi nhận tương tác thành công");
    }

    private void evictRecommendationCache(Long accountId) {
        if (redisService == null || accountId == null) return;
        redisService.delete(java.util.List.of(
                "rec:jobs:" + accountId + ":p0:s30",
                "rec:jobs:" + accountId + ":p0:s10",
                "rec:jobs:" + accountId + ":p0:s6"
        ));
    }

    public void recordView(Long candidateId, Long jobId) {
        recordInternal(candidateId, jobId, "VIEW");
    }

    public void recordSearchClick(Long candidateId, Long jobId) {
        recordInternal(candidateId, jobId, "SEARCH_CLICK");
    }

    public void recordSave(Long candidateId, Long jobId) {
        recordInternal(candidateId, jobId, "SAVE");
    }

    public void recordApply(Long candidateId, Long jobId) {
        recordInternal(candidateId, jobId, "APPLY");
    }

    private void recordInternal(Long candidateId, Long jobId, String actionType) {
        if (candidateId == null || jobId == null) return;
        Candidate candidate = candidateRepository.findById(candidateId).orElse(null);
        JobPost jobPost = jobPostRepository.findById(jobId).orElse(null);
        if (candidate == null || jobPost == null) return;

        doRecord(candidate, jobPost, actionType);
    }

    private void doRecord(Candidate candidate, JobPost jobPost, String actionType) {
        // 1. Khóa hàng Candidate để tránh race condition khi ghi đồng thời từ cùng 1 ứng viên
        candidateRepository.findByIdForUpdate(candidate.getId());

        LocalDateTime now = LocalDateTime.now();

        // 2. Chống spam / trùng lặp trong vòng 30 phút đối với VIEW và SEARCH_CLICK
        if ("VIEW".equalsIgnoreCase(actionType) || "SEARCH_CLICK".equalsIgnoreCase(actionType)) {
            Optional<CandidateJobInteraction> recentInteraction = interactionRepository
                    .findTopByCandidate_IdAndJobPost_IdAndActionTypeOrderByCreatedAtDesc(
                            candidate.getId(), jobPost.getId(), actionType.toUpperCase());

            if (recentInteraction.isPresent()) {
                CandidateJobInteraction existing = recentInteraction.get();
                if (existing.getCreatedAt().isAfter(now.minusMinutes(DEDUP_WINDOW_MINUTES))) {
                    // Cập nhật lại thời gian tương tác gần nhất thay vì chèn bản ghi mới
                    existing.setCreatedAt(now);
                    interactionRepository.save(existing);
                    return;
                }
            }
        }

        // 3. Chèn bản ghi tương tác mới
        CandidateJobInteraction interaction = CandidateJobInteraction.builder()
                .candidate(candidate)
                .jobPost(jobPost)
                .actionType(actionType.toUpperCase())
                .createdAt(now)
                .build();
        interactionRepository.save(interaction);

        // 4. Kiểm tra giới hạn 50 bản ghi và dọn dẹp bản ghi cũ nhất nếu vượt quá 50
        long count = interactionRepository.countByCandidate_Id(candidate.getId());
        if (count > MAX_INTERACTION_HISTORY) {
            int deleteCount = (int) (count - MAX_INTERACTION_HISTORY);
            interactionRepository.deleteOldestByCandidateId(candidate.getId(), deleteCount);
            log.debug("Đã dọn dẹp {} bản ghi tương tác cũ của ứng viên ID {}", deleteCount, candidate.getId());
        }
    }
}
