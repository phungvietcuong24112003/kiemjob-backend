package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.SearchConceptAlias;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface SearchConceptAliasRepository extends JpaRepository<SearchConceptAlias, Long> {

    @Query("SELECT a FROM SearchConceptAlias a JOIN FETCH a.concept c WHERE c.isActive = true")
    List<SearchConceptAlias> findAllActiveWithConcept();
}
