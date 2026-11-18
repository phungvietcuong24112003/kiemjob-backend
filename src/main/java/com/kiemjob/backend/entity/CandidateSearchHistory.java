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
    name = "candidate_search_history",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uq_candidate_search_history",
            columnNames = {"candidate_id", "keyword"}
        )
    },
    indexes = {
        @Index(name = "idx_search_history_candidate_time", columnList = "candidate_id, searched_at DESC"),
        @Index(name = "idx_search_history_candidate_cleanup", columnList = "candidate_id, searched_at ASC, id ASC"),
        @Index(name = "idx_search_history_keyword", columnList = "keyword")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CandidateSearchHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "candidate_id", nullable = false)
    private Candidate candidate;

    @Column(name = "keyword", nullable = false, length = 255)
    private String keyword;

    @Column(name = "searched_at", nullable = false)
    private LocalDateTime searchedAt;

    @PrePersist
    protected void onCreate() {
        if (searchedAt == null) {
            searchedAt = LocalDateTime.now();
        }
    }
}
