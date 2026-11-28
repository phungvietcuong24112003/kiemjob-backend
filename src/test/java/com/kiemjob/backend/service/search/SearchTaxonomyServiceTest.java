package com.kiemjob.backend.service.search;

import com.kiemjob.backend.entity.SearchConcept;
import com.kiemjob.backend.entity.SearchConceptAlias;
import com.kiemjob.backend.entity.SearchConceptRelation;
import com.kiemjob.backend.repository.SearchConceptAliasRepository;
import com.kiemjob.backend.repository.SearchConceptRelationRepository;
import com.kiemjob.backend.repository.SearchConceptRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SearchTaxonomyServiceTest {

    @Mock
    private SearchConceptRepository conceptRepository;
    @Mock
    private SearchConceptAliasRepository aliasRepository;
    @Mock
    private SearchConceptRelationRepository relationRepository;

    private SearchTaxonomyService taxonomyService;

    @BeforeEach
    void setUp() {
        taxonomyService = new SearchTaxonomyService(conceptRepository, aliasRepository, relationRepository);

        SearchConcept domainIt = concept(1L, "DOMAIN_IT", "DOMAIN", "Công nghệ thông tin", 4L);
        SearchConcept roleBackend = concept(2L, "ROLE_BACKEND_DEV", "ROLE", "Backend Developer", null);
        SearchConcept roleFrontend = concept(3L, "ROLE_FRONTEND_DEV", "ROLE", "Frontend Developer", 2L);
        SearchConcept roleJava = concept(4L, "ROLE_JAVA_DEV", "ROLE", "Java Developer", null);
        SearchConcept skillSpring = concept(5L, "SKILL_SPRING_BOOT", "SKILL", "Spring Boot", null);

        when(conceptRepository.findByIsActiveTrue()).thenReturn(List.of(domainIt, roleBackend, roleFrontend, roleJava, skillSpring));

        when(aliasRepository.findAllActiveWithConcept()).thenReturn(List.of(
                alias(1L, domainIt, "Công nghệ thông tin", "cong nghe thong tin", "congnghethongtin", "EXACT"),
                alias(2L, domainIt, "IT", "it", "it", "ABBREVIATION"),
                alias(3L, roleBackend, "Backend", "backend", "backend", "SYNONYM"),
                alias(4L, roleFrontend, "Frontend", "frontend", "frontend", "SYNONYM"),
                alias(5L, roleJava, "Java Developer", "java developer", "javadeveloper", "EXACT"),
                alias(6L, skillSpring, "Spring Boot", "spring boot", "springboot", "EXACT")
        ));

        when(relationRepository.findAllActiveWithConcepts()).thenReturn(List.of(
                relation(1L, domainIt, roleBackend, "HAS_ROLE"),
                relation(2L, domainIt, roleFrontend, "HAS_ROLE"),
                relation(3L, roleBackend, roleJava, "EQUIVALENT_ROLE"),
                relation(4L, roleBackend, skillSpring, "REQUIRES_SKILL")
        ));
    }

    @Test
    void expandQuery_domainCompactExpandsToRolesAndCategory() {
        var exp = taxonomyService.expandQuery("congnghethongtin");
        assertTrue(exp.categoryIds().contains(4L));
        assertTrue(exp.roleTerms().contains("backend developer"));
        assertTrue(exp.roleTerms().contains("frontend developer"));
    }

    @Test
    void expandQuery_backendDoesNotLeakToFrontendOrWholeDomain() {
        var exp = taxonomyService.expandQuery("Backend");
        assertTrue(exp.roleTerms().contains("java developer"));
        assertTrue(exp.skillTerms().contains("spring boot"));
        assertFalse(exp.roleTerms().contains("frontend developer"));
        assertTrue(exp.categoryIds().isEmpty());
    }

    private SearchConcept concept(Long id, String code, String type, String name, Long catId) {
        SearchConcept c = new SearchConcept();
        c.setId(id);
        c.setCode(code);
        c.setConceptType(type);
        c.setCanonicalName(name);
        c.setCategoryId(catId);
        c.setIsActive(true);
        return c;
    }

    private SearchConceptAlias alias(Long id, SearchConcept c, String text, String folded, String compact, String strength) {
        SearchConceptAlias a = new SearchConceptAlias();
        a.setId(id);
        a.setConcept(c);
        a.setAliasText(text);
        a.setAliasFolded(folded);
        a.setAliasCompact(compact);
        a.setMatchStrength(strength);
        return a;
    }

    private SearchConceptRelation relation(Long id, SearchConcept s, SearchConcept t, String type) {
        SearchConceptRelation r = new SearchConceptRelation();
        r.setId(id);
        r.setSourceConcept(s);
        r.setTargetConcept(t);
        r.setRelationType(type);
        r.setWeight(BigDecimal.ONE);
        return r;
    }
}
