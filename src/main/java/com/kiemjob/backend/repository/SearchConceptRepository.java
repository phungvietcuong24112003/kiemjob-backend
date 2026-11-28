package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.SearchConcept;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SearchConceptRepository extends JpaRepository<SearchConcept, Long> {
    List<SearchConcept> findByIsActiveTrue();
}
