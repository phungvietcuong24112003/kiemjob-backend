package com.kiemjob.backend.entity;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "cv_job_matches",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_cv_job_matches_cv_job", columnNames = {"cv_id", "job_post_id"})
    },
    indexes = {
        @Index(name = "idx_cv_job_matches_job_score", columnList = "job_post_id, overall_score"),
        @Index(name = "idx_cv_job_matches_application", columnList = "application_id")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CvJobMatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cv_id", nullable = false)
    private Cv cv;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_post_id", nullable = false)
    private JobPost jobPost;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "application_id")
    private Application application;

    @Builder.Default
    @Column(name = "status", nullable = false, length = 20)
    private String status = "PENDING";

    @Column(name = "overall_score")
    private Short overallScore;

    @Column(name = "skill_score")
    private Short skillScore;

    @Column(name = "experience_score")
    private Short experienceScore;

    @Column(name = "job_relevance_score")
    private Short jobRelevanceScore;

    @Column(name = "technology_score")
    private Short technologyScore;

    @Column(name = "education_score")
    private Short educationScore;

    @Column(name = "supplementary_skill_score")
    private Short supplementarySkillScore;

    @Column(name = "confidence", length = 20)
    private String confidence;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_json", columnDefinition = "jsonb")
    private JsonNode resultJson;

    @Column(name = "cv_hash", nullable = false, length = 64)
    private String cvHash;

    @Column(name = "job_hash", nullable = false, length = 64)
    private String jobHash;

    @Builder.Default
    @Column(name = "algorithm_version", nullable = false, length = 30)
    private String algorithmVersion = "v1-nlp-tfidf";

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
        if (status == null || status.isBlank()) {
            status = "PENDING";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
