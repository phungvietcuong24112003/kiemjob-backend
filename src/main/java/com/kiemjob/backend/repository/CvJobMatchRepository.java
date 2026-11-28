package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.CvJobMatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CvJobMatchRepository extends JpaRepository<CvJobMatch, Long> {

    Optional<CvJobMatch> findByCv_IdAndJobPost_Id(Long cvId, Long jobPostId);

    Optional<CvJobMatch> findByApplication_Id(Long applicationId);

    List<CvJobMatch> findByApplication_IdIn(Collection<Long> applicationIds);

    List<CvJobMatch> findByJobPost_IdAndStatusOrderByOverallScoreDesc(Long jobPostId, String status);
}
