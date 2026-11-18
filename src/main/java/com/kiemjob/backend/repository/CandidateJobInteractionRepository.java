package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.CandidateJobInteraction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CandidateJobInteractionRepository extends JpaRepository<CandidateJobInteraction, Long> {

    long countByCandidate_Id(Long candidateId);

    Optional<CandidateJobInteraction> findTopByCandidate_IdAndJobPost_IdAndActionTypeOrderByCreatedAtDesc(
            Long candidateId, Long jobId, String actionType);

    List<CandidateJobInteraction> findTop50ByCandidate_IdOrderByCreatedAtDesc(Long candidateId);

    @Modifying
    @Query(value = """
            DELETE FROM candidate_job_interactions
            WHERE id IN (
                SELECT id FROM candidate_job_interactions
                WHERE candidate_id = :candidateId
                ORDER BY created_at ASC, id ASC
                LIMIT :deleteCount
            )
            """, nativeQuery = true)
    int deleteOldestByCandidateId(@Param("candidateId") Long candidateId, @Param("deleteCount") int deleteCount);

    long countByJobPost_Id(Long jobId);
}
