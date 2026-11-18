package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.JobsCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface JobsCategoryRepository
        extends JpaRepository<JobsCategory, Long> {

    List<JobsCategory> findAllByOrderByNameAsc();

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    @org.springframework.data.jpa.repository.Query(value = """
        SELECT name FROM jobs_categories
        WHERE LOWER(name) LIKE LOWER(CONCAT('%', :query, '%'))
        LIMIT :limit
        """, nativeQuery = true)
    List<String> findNamesMatching(@org.springframework.data.repository.query.Param("query") String query,
                                  @org.springframework.data.repository.query.Param("limit") int limit);
}