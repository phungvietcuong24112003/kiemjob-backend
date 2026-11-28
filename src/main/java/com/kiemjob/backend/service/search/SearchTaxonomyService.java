package com.kiemjob.backend.service.search;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.kiemjob.backend.entity.SearchConcept;
import com.kiemjob.backend.entity.SearchConceptAlias;
import com.kiemjob.backend.entity.SearchConceptRelation;
import com.kiemjob.backend.repository.SearchConceptAliasRepository;
import com.kiemjob.backend.repository.SearchConceptRelationRepository;
import com.kiemjob.backend.repository.SearchConceptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Dịch vụ mở rộng từ khóa dựa trên Từ điển Ngành nghề (Data-Driven Taxonomy).
 * Sử dụng Caffeine in-memory cache (TTL 10 phút) để tra cứu nhanh, không phụ thuộc Redis.
 */
@Service
@RequiredArgsConstructor
public class SearchTaxonomyService {

    private static final String CACHE_KEY = "ACTIVE_TAXONOMY";

    private final SearchConceptRepository conceptRepository;
    private final SearchConceptAliasRepository aliasRepository;
    private final SearchConceptRelationRepository relationRepository;

    private final Cache<String, TaxonomySnapshot> taxonomyCache = Caffeine.newBuilder()
            .maximumSize(4)
            .expireAfterWrite(10, TimeUnit.MINUTES)
            .build();

    public void evictCache() {
        taxonomyCache.invalidateAll();
    }

    @Transactional(readOnly = true)
    public QueryExpansion expandQuery(String rawKeyword) {
        String folded = VietnameseTextNormalizer.fold(rawKeyword);
        String compact = VietnameseTextNormalizer.compact(rawKeyword);

        if (folded.isEmpty()) {
            return QueryExpansion.empty();
        }

        TaxonomySnapshot snapshot = getSnapshot();

        Set<Long> matchedConceptIds = new LinkedHashSet<>();
        // 1. Khớp chính xác alias_folded hoặc alias_compact
        matchedConceptIds.addAll(snapshot.byFolded.getOrDefault(folded, List.of()));
        matchedConceptIds.addAll(snapshot.byCompact.getOrDefault(compact, List.of()));

        Set<String> exactAliases = new LinkedHashSet<>();
        Set<String> exactCompactAliases = new LinkedHashSet<>();
        Set<String> roleTerms = new LinkedHashSet<>();
        Set<String> skillTerms = new LinkedHashSet<>();
        Set<Long> categoryIds = new LinkedHashSet<>();
        Set<String> suggestionLabels = new LinkedHashSet<>();

        for (Long conceptId : matchedConceptIds) {
            SearchConcept concept = snapshot.conceptsById.get(conceptId);
            if (concept == null) continue;

            if (concept.getCategoryId() != null) {
                categoryIds.add(concept.getCategoryId());
            }
            suggestionLabels.add(concept.getCanonicalName());

            // Thêm các alias của chính concept đó
            for (SearchConceptAlias alias : snapshot.aliasesByConcept.getOrDefault(conceptId, List.of())) {
                if (!alias.getAliasFolded().isEmpty()) {
                    exactAliases.add(alias.getAliasFolded());
                    suggestionLabels.add(alias.getAliasText());
                }
                if (!alias.getAliasCompact().isEmpty()) {
                    exactCompactAliases.add(alias.getAliasCompact());
                }
            }

            // Mở rộng có kiểm soát theo loại concept (không mở rộng ngược ROLE -> DOMAIN)
            List<SearchConceptRelation> relations = snapshot.relationsBySource.getOrDefault(conceptId, List.of());
            for (SearchConceptRelation rel : relations) {
                SearchConcept target = rel.getTargetConcept();
                String relType = rel.getRelationType();

                if ("DOMAIN".equals(concept.getConceptType()) && "HAS_ROLE".equals(relType)) {
                    addTargetTerms(snapshot, target, roleTerms, suggestionLabels);
                    if (target.getCategoryId() != null) {
                        categoryIds.add(target.getCategoryId());
                    }
                } else if ("ROLE".equals(concept.getConceptType()) && "EQUIVALENT_ROLE".equals(relType)) {
                    addTargetTerms(snapshot, target, roleTerms, suggestionLabels);
                } else if ("ROLE".equals(concept.getConceptType()) && "REQUIRES_SKILL".equals(relType)) {
                    addTargetTerms(snapshot, target, skillTerms, suggestionLabels);
                } else if ("SKILL".equals(concept.getConceptType()) && "RELATED_TO".equals(relType)) {
                    if ("ROLE".equals(target.getConceptType())) {
                        addTargetTerms(snapshot, target, roleTerms, suggestionLabels);
                    } else {
                        addTargetTerms(snapshot, target, skillTerms, suggestionLabels);
                    }
                }
            }
        }

        return new QueryExpansion(
                folded,
                compact,
                List.copyOf(exactAliases),
                List.copyOf(exactCompactAliases),
                List.copyOf(roleTerms),
                List.copyOf(skillTerms),
                List.copyOf(categoryIds),
                List.copyOf(suggestionLabels)
        );
    }

    /**
     * Tìm các nhãn gợi ý cho Autocomplete khi người dùng gõ không dấu hoặc viết liền.
     */
    @Transactional(readOnly = true)
    public List<String> findAutocompleteSuggestions(String rawQuery, int limit) {
        String folded = VietnameseTextNormalizer.fold(rawQuery);
        String compact = VietnameseTextNormalizer.compact(rawQuery);
        if (folded.length() < 2) {
            return List.of();
        }

        TaxonomySnapshot snapshot = getSnapshot();
        Set<String> results = new LinkedHashSet<>();

        for (SearchConceptAlias alias : snapshot.allAliases) {
            if (alias.getAliasFolded().contains(folded) || (!compact.isEmpty() && alias.getAliasCompact().contains(compact))) {
                results.add(alias.getConcept().getCanonicalName());
                if (results.size() >= limit) {
                    break;
                }
            }
        }
        return new ArrayList<>(results);
    }

    private void addTargetTerms(
            TaxonomySnapshot snapshot,
            SearchConcept target,
            Set<String> targetSet,
            Set<String> suggestionLabels
    ) {
        String canonicalFolded = VietnameseTextNormalizer.fold(target.getCanonicalName());
        if (!canonicalFolded.isEmpty()) {
            targetSet.add(canonicalFolded);
        }
        suggestionLabels.add(target.getCanonicalName());

        for (SearchConceptAlias alias : snapshot.aliasesByConcept.getOrDefault(target.getId(), List.of())) {
            if (!"ABBREVIATION".equals(alias.getMatchStrength()) && !alias.getAliasFolded().isEmpty()) {
                targetSet.add(alias.getAliasFolded());
            }
        }
    }

    private TaxonomySnapshot getSnapshot() {
        return taxonomyCache.get(CACHE_KEY, k -> loadSnapshotFromDb());
    }

    private TaxonomySnapshot loadSnapshotFromDb() {
        List<SearchConcept> concepts = conceptRepository.findByIsActiveTrue();
        List<SearchConceptAlias> aliases = aliasRepository.findAllActiveWithConcept();
        List<SearchConceptRelation> relations = relationRepository.findAllActiveWithConcepts();

        Map<Long, SearchConcept> conceptsById = new HashMap<>();
        for (SearchConcept c : concepts) {
            conceptsById.put(c.getId(), c);
        }

        Map<String, List<Long>> byFolded = new HashMap<>();
        Map<String, List<Long>> byCompact = new HashMap<>();
        Map<Long, List<SearchConceptAlias>> aliasesByConcept = new HashMap<>();

        for (SearchConceptAlias a : aliases) {
            Long cid = a.getConcept().getId();
            byFolded.computeIfAbsent(a.getAliasFolded(), k -> new ArrayList<>()).add(cid);
            byCompact.computeIfAbsent(a.getAliasCompact(), k -> new ArrayList<>()).add(cid);
            aliasesByConcept.computeIfAbsent(cid, k -> new ArrayList<>()).add(a);
        }

        Map<Long, List<SearchConceptRelation>> relationsBySource = new HashMap<>();
        for (SearchConceptRelation r : relations) {
            relationsBySource.computeIfAbsent(r.getSourceConcept().getId(), k -> new ArrayList<>()).add(r);
        }

        return new TaxonomySnapshot(
                conceptsById,
                byFolded,
                byCompact,
                aliasesByConcept,
                relationsBySource,
                aliases
        );
    }

    private record TaxonomySnapshot(
            Map<Long, SearchConcept> conceptsById,
            Map<String, List<Long>> byFolded,
            Map<String, List<Long>> byCompact,
            Map<Long, List<SearchConceptAlias>> aliasesByConcept,
            Map<Long, List<SearchConceptRelation>> relationsBySource,
            List<SearchConceptAlias> allAliases
    ) {
    }

    public record QueryExpansion(
            String foldedKeyword,
            String compactKeyword,
            List<String> exactAliases,
            List<String> exactCompactAliases,
            List<String> roleTerms,
            List<String> skillTerms,
            List<Long> categoryIds,
            List<String> suggestionLabels
    ) {
        public static QueryExpansion empty() {
            return new QueryExpansion("", "", List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }
    }
}
