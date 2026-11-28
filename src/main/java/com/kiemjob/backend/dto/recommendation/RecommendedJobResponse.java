package com.kiemjob.backend.dto.recommendation;

import com.kiemjob.backend.dto.job.JobAddressResponse;
import com.kiemjob.backend.dto.job.JobPostResponse;
import com.kiemjob.backend.entity.JobPost;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
public class RecommendedJobResponse extends JobPostResponse {

    private int matchScore;
    private List<String> matchReasons = new ArrayList<>();
    private List<String> skills = new ArrayList<>();

    public static RecommendedJobResponse fromEntity(
            JobPost entity,
            List<JobAddressResponse> addresses,
            int matchScore,
            List<String> matchReasons,
            List<String> skills
    ) {
        JobPostResponse base = JobPostResponse.fromEntity(entity, addresses);
        RecommendedJobResponse response = new RecommendedJobResponse();

        response.setId(base.getId());
        response.setCompanyId(base.getCompanyId());
        response.setCompanyName(base.getCompanyName());
        response.setCompanyLogo(base.getCompanyLogo());
        response.setCompanyMembershipTier(base.getCompanyMembershipTier());
        response.setCategoryId(base.getCategoryId());
        response.setCategoryName(base.getCategoryName());
        response.setPostedById(base.getPostedById());
        response.setStatus(base.getStatus());
        response.setTitle(base.getTitle());
        response.setEducationalRequirement(base.getEducationalRequirement());
        response.setApplicationDeadline(base.getApplicationDeadline());
        response.setVacancies(base.getVacancies());
        response.setWorkingMode(base.getWorkingMode());
        response.setSalaryMin(base.getSalaryMin());
        response.setSalaryMax(base.getSalaryMax());
        response.setPostedAt(base.getPostedAt());
        response.setIsFeatured(base.getIsFeatured());
        response.setFeaturedUntil(base.getFeaturedUntil());
        response.setAddresses(base.getAddresses());
        response.setLocation(base.getLocation());
        response.setLatestModeration(base.getLatestModeration());

        response.setMatchScore(matchScore);
        if (matchReasons != null) {
            response.setMatchReasons(matchReasons);
        }
        if (skills != null) {
            response.setSkills(skills);
        }

        return response;
    }
}
