package com.kiemjob.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "search_concepts")
@Getter
@Setter
@NoArgsConstructor
public class SearchConcept {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 100)
    private String code;

    @Column(name = "concept_type", nullable = false, length = 20)
    private String conceptType;

    @Column(name = "canonical_name", nullable = false, length = 200)
    private String canonicalName;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;
}
