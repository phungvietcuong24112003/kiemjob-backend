package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.CandidateSearchHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CandidateSearchHistoryRepository extends JpaRepository<CandidateSearchHistory, Long> {

    long countByCandidate_Id(Long candidateId);

    Optional<CandidateSearchHistory> findByCandidate_IdAndKeyword(Long candidateId, String keyword);

    List<CandidateSearchHistory> findByCandidate_IdOrderBySearchedAtDesc(Long candidateId);

    List<CandidateSearchHistory> findTop10ByCandidate_IdOrderBySearchedAtDesc(Long candidateId);

    List<CandidateSearchHistory> findTop5ByCandidate_IdOrderBySearchedAtDesc(Long candidateId);

    void deleteByIdAndCandidate_Id(Long id, Long candidateId);

    void deleteByCandidate_Id(Long candidateId);

    @Modifying
    @Query(value = """
            DELETE FROM candidate_search_history
            WHERE id IN (
                SELECT id FROM candidate_search_history
                WHERE candidate_id = :candidateId
                ORDER BY searched_at ASC, id ASC
                LIMIT :deleteCount
            )
            """, nativeQuery = true)
    int deleteOldestByCandidateId(@Param("candidateId") Long candidateId, @Param("deleteCount") int deleteCount);

    @Modifying
    @Query("DELETE FROM CandidateSearchHistory c WHERE c.candidate.id = :candidateId AND c.searchedAt < :cutoff")
    int deleteOlderThanByCandidateId(@Param("candidateId") Long candidateId, @Param("cutoff") LocalDateTime cutoff);

    @Modifying
    @Query("DELETE FROM CandidateSearchHistory c WHERE c.searchedAt < :cutoff")
    int deleteAllOlderThan(@Param("cutoff") LocalDateTime cutoff);

    @Query(value = """
            SELECT keyword
            FROM candidate_search_history
            WHERE searched_at >= :since
            GROUP BY keyword
            ORDER BY COUNT(*) DESC, MAX(searched_at) DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<String> findTrendingKeywords(@Param("since") LocalDateTime since, @Param("limit") int limit);

    @Modifying
    @Query(value = """
            INSERT INTO candidate_search_history (candidate_id, keyword, searched_at)
            VALUES (:candidateId, :keyword, :searchedAt)
            ON CONFLICT (candidate_id, keyword)
            DO UPDATE SET searched_at = EXCLUDED.searched_at
            """, nativeQuery = true)
    int upsertKeyword(@Param("candidateId") Long candidateId,
                      @Param("keyword") String keyword,
                      @Param("searchedAt") LocalDateTime searchedAt);
}
