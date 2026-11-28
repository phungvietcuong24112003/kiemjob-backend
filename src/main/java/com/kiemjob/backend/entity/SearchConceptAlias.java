package com.kiemjob.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "search_concept_aliases")
@Getter
@Setter
@NoArgsConstructor
public class SearchConceptAlias {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "concept_id", nullable = false)
    private SearchConcept concept;

    @Column(name = "alias_text", nullable = false, length = 200)
    private String aliasText;

    @Column(name = "alias_folded", nullable = false, length = 200)
    private String aliasFolded;

    @Column(name = "alias_compact", nullable = false, length = 200)
    private String aliasCompact;

    @Column(name = "match_strength", nullable = false, length = 20)
    private String matchStrength = "SYNONYM";
}
