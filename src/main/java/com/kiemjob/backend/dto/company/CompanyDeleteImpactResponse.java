package com.kiemjob.backend.dto.company;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CompanyDeleteImpactResponse {
    private Long companyId;
    private String companyName;
    private String status;
    private long openJobsCount;
    private long draftJobsCount;
    private long closedOrExpiredJobsCount;
    private long applicationsCount;
    private long interviewsCount;
    private long conversationsCount;
    private long featuredOrdersCount;
    private long jobPostingOrdersCount;
    private long recruitersCount;
    private boolean canHardDelete;
    private List<String> hardDeleteBlockReasons;
}
