package com.kiemjob.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "search_concept_relations")
@Getter
@Setter
@NoArgsConstructor
public class SearchConceptRelation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_concept_id", nullable = false)
    private SearchConcept sourceConcept;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_concept_id", nullable = false)
    private SearchConcept targetConcept;

    @Column(name = "relation_type", nullable = false, length = 30)
    private String relationType;

    @Column(name = "weight", nullable = false, precision = 4, scale = 2)
    private BigDecimal weight = BigDecimal.ONE;
}
