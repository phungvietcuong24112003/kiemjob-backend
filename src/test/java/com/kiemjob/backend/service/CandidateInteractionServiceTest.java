package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.recommendation.InteractionRequest;
import com.kiemjob.backend.dto.recommendation.InteractionResponse;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.CandidateJobInteraction;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.repository.CandidateJobInteractionRepository;
import com.kiemjob.backend.repository.CandidateRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CandidateInteractionServiceTest {

    @Mock
    private CandidateJobInteractionRepository interactionRepository;

    @Mock
    private CandidateRepository candidateRepository;

    @Mock
    private JobPostRepository jobPostRepository;

    @InjectMocks
    private CandidateInteractionService interactionService;

    private Candidate candidate;
    private JobPost jobPost;

    @BeforeEach
    void setUp() {
        candidate = new Candidate();
        ReflectionTestUtils.setField(candidate, "id", 1L);
        candidate.setAccountId(100L);

        jobPost = new JobPost();
        ReflectionTestUtils.setField(jobPost, "id", 50L);
        jobPost.setTitle("Senior Java Developer");
    }

    @Test
    @DisplayName("Ghi nhận tương tác VIEW lần đầu thành công")
    void recordInteraction_firstView_createsNewRecord() {
        InteractionRequest req = new InteractionRequest(50L, "VIEW");
        when(candidateRepository.findByAccountId(100L)).thenReturn(Optional.of(candidate));
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));
        when(candidateRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(candidate));
        when(interactionRepository.findTopByCandidate_IdAndJobPost_IdAndActionTypeOrderByCreatedAtDesc(1L, 50L, "VIEW"))
                .thenReturn(Optional.empty());
        when(interactionRepository.countByCandidate_Id(1L)).thenReturn(1L);

        InteractionResponse response = interactionService.recordInteraction(100L, req);

        assertThat(response.isSuccess()).isTrue();
        ArgumentCaptor<CandidateJobInteraction> captor = ArgumentCaptor.forClass(CandidateJobInteraction.class);
        verify(interactionRepository).save(captor.capture());
        assertThat(captor.getValue().getActionType()).isEqualTo("VIEW");
        assertThat(captor.getValue().getJobPost().getId()).isEqualTo(50L);
    }

    @Test
    @DisplayName("Deduplication 30 phút: VIEW lại cùng job trong 30 phút chỉ cập nhật thời gian, không tạo bản ghi mới")
    void recordInteraction_duplicateViewWithin30Mins_updatesExisting() {
        InteractionRequest req = new InteractionRequest(50L, "VIEW");
        CandidateJobInteraction existing = CandidateJobInteraction.builder()
                .id(99L)
                .candidate(candidate)
                .jobPost(jobPost)
                .actionType("VIEW")
                .createdAt(LocalDateTime.now().minusMinutes(10))
                .build();

        when(candidateRepository.findByAccountId(100L)).thenReturn(Optional.of(candidate));
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));
        when(candidateRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(candidate));
        when(interactionRepository.findTopByCandidate_IdAndJobPost_IdAndActionTypeOrderByCreatedAtDesc(1L, 50L, "VIEW"))
                .thenReturn(Optional.of(existing));

        InteractionResponse response = interactionService.recordInteraction(100L, req);

        assertThat(response.isSuccess()).isTrue();
        // Phải save đối tượng existing với thời gian mới hơn
        verify(interactionRepository).save(existing);
        // Không kiểm tra count hay delete vì không chèn thêm bản ghi mới
        verify(interactionRepository, never()).countByCandidate_Id(anyLong());
        verify(interactionRepository, never()).deleteOldestByCandidateId(anyLong(), anyInt());
    }

    @Test
    @DisplayName("Giới hạn 50 bản ghi: Khi đạt bản ghi thứ 51, tự động xóa bản ghi cũ nhất để duy trì 50")
    void recordInteraction_overflow51Records_deletesOldest() {
        InteractionRequest req = new InteractionRequest(50L, "APPLY");
        when(candidateRepository.findByAccountId(100L)).thenReturn(Optional.of(candidate));
        when(jobPostRepository.findById(50L)).thenReturn(Optional.of(jobPost));
        when(candidateRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(candidate));
        when(interactionRepository.countByCandidate_Id(1L)).thenReturn(51L);

        InteractionResponse response = interactionService.recordInteraction(100L, req);

        assertThat(response.isSuccess()).isTrue();
        verify(interactionRepository).save(any(CandidateJobInteraction.class));
        // Xóa đúng 1 bản ghi cũ nhất (51 - 50 = 1)
        verify(interactionRepository).deleteOldestByCandidateId(1L, 1);
    }
}
