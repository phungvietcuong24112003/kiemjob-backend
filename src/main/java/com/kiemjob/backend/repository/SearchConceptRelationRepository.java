package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.SearchConceptRelation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface SearchConceptRelationRepository extends JpaRepository<SearchConceptRelation, Long> {

    @Query("SELECT r FROM SearchConceptRelation r JOIN FETCH r.sourceConcept s JOIN FETCH r.targetConcept t WHERE s.isActive = true AND t.isActive = true")
    List<SearchConceptRelation> findAllActiveWithConcepts();
}
