package com.kiemjob.backend.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "candidate_job_interactions",
    indexes = {
        @Index(name = "idx_interactions_candidate_action_time", columnList = "candidate_id, action_type, created_at DESC"),
        @Index(name = "idx_interactions_candidate_cleanup", columnList = "candidate_id, created_at ASC, id ASC"),
        @Index(name = "idx_interactions_job_id", columnList = "job_id"),
        @Index(name = "idx_interactions_created_at", columnList = "created_at DESC")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CandidateJobInteraction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "candidate_id", nullable = false)
    private Candidate candidate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    private JobPost jobPost;

    @Column(name = "action_type", nullable = false, length = 20)
    private String actionType;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
