package com.kiemjob.backend.service.search;

import com.kiemjob.backend.entity.JobDetail;
import com.kiemjob.backend.entity.JobPost;
import com.kiemjob.backend.entity.JobPostSpecialization;
import com.kiemjob.backend.entity.JobSkill;
import com.kiemjob.backend.repository.JobDetailRepository;
import com.kiemjob.backend.repository.JobPostRepository;
import com.kiemjob.backend.repository.JobPostSpecializationRepository;
import com.kiemjob.backend.repository.JobSkillRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Dịch vụ đồng bộ bảng tài liệu tìm kiếm `job_post_search_docs` trong cùng Transaction
 * khi tin tuyển dụng, mô tả chi tiết, kỹ năng, chuyên môn, danh mục hoặc công ty thay đổi.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JobSearchIndexService {

    private final JobPostRepository jobPostRepository;
    private final JobDetailRepository jobDetailRepository;
    private final JobSkillRepository jobSkillRepository;
    private final JobPostSpecializationRepository postSpecializationRepository;
    private final NamedParameterJdbcTemplate jdbcTemplate;

    private static final String UPSERT_SQL = """
            INSERT INTO job_post_search_docs (
                job_post_id,
                title_folded,
                title_compact,
                category_folded,
                category_compact,
                skills_folded,
                skills_compact,
                specializations_folded,
                company_folded,
                details_folded,
                search_vector,
                updated_at
            ) VALUES (
                :jobPostId,
                :titleFolded,
                :titleCompact,
                :categoryFolded,
                :categoryCompact,
                :skillsFolded,
                :skillsCompact,
                :specializationsFolded,
                :companyFolded,
                :detailsFolded,
                setweight(to_tsvector('simple', :titleFolded), 'A') ||
                setweight(to_tsvector('simple', :skillsFolded || ' ' || :specializationsFolded), 'B') ||
                setweight(to_tsvector('simple', :categoryFolded || ' ' || :companyFolded), 'C') ||
                setweight(to_tsvector('simple', :detailsFolded), 'D'),
                CURRENT_TIMESTAMP
            )
            ON CONFLICT (job_post_id) DO UPDATE SET
                title_folded = EXCLUDED.title_folded,
                title_compact = EXCLUDED.title_compact,
                category_folded = EXCLUDED.category_folded,
                category_compact = EXCLUDED.category_compact,
                skills_folded = EXCLUDED.skills_folded,
                skills_compact = EXCLUDED.skills_compact,
                specializations_folded = EXCLUDED.specializations_folded,
                company_folded = EXCLUDED.company_folded,
                details_folded = EXCLUDED.details_folded,
                search_vector = EXCLUDED.search_vector,
                updated_at = CURRENT_TIMESTAMP
            """;

    @Transactional
    public void reindexJobPost(Long jobPostId) {
        if (jobPostId == null) {
            return;
        }
        JobPost jp = jobPostRepository.findById(jobPostId).orElse(null);
        if (jp == null) {
            return;
        }
        upsertSearchDoc(jp);
    }

    @Transactional
    public void reindexByCategoryId(Long categoryId) {
        if (categoryId == null) return;
        List<JobPost> posts = jobPostRepository.findByCategory_IdOrderByPostedAtDesc(categoryId);
        for (JobPost post : posts) {
            upsertSearchDoc(post);
        }
    }

    @Transactional
    public void reindexByCompanyId(Long companyId) {
        if (companyId == null) return;
        List<JobPost> posts = jobPostRepository.findByCompany_IdOrderByPostedAtDesc(companyId);
        for (JobPost post : posts) {
            upsertSearchDoc(post);
        }
    }

    @Transactional
    public int reindexAllInBatches(int batchSize) {
        int safeBatch = Math.max(50, Math.min(batchSize, 500));
        int page = 0;
        int totalIndexed = 0;
        while (true) {
            var batch = jobPostRepository.findAll(PageRequest.of(page, safeBatch));
            if (batch.isEmpty()) {
                break;
            }
            for (JobPost post : batch.getContent()) {
                upsertSearchDoc(post);
                totalIndexed++;
            }
            if (!batch.hasNext()) {
                break;
            }
            page++;
        }
        log.info("Đã reindex {} tin tuyển dụng vào job_post_search_docs", totalIndexed);
        return totalIndexed;
    }

    private void upsertSearchDoc(JobPost jp) {
        Long jobId = jp.getId();

        String titleFolded = VietnameseTextNormalizer.fold(jp.getTitle());
        String titleCompact = VietnameseTextNormalizer.compact(jp.getTitle());

        String categoryName = jp.getCategory() != null ? jp.getCategory().getName() : "";
        String categoryFolded = VietnameseTextNormalizer.fold(categoryName);
        String categoryCompact = VietnameseTextNormalizer.compact(categoryName);

        String companyName = jp.getCompany() != null ? jp.getCompany().getName() : "";
        String companyFolded = VietnameseTextNormalizer.fold(companyName);

        List<JobSkill> jobSkills = jobSkillRepository.findByJobPost_IdOrderByIdAsc(jobId);
        String rawSkillsWithDesc = jobSkills.stream()
                .map(js -> {
                    String sName = js.getSkill() != null ? js.getSkill().getName() : "";
                    String desc = js.getDescription() != null ? js.getDescription() : "";
                    return sName + " " + desc;
                })
                .collect(Collectors.joining(" "));
        String rawSkillNamesOnly = jobSkills.stream()
                .map(js -> js.getSkill() != null ? js.getSkill().getName() : "")
                .collect(Collectors.joining(" "));

        String requiredSkillsJoined = jp.getRequiredSkills() != null
                ? jp.getRequiredSkills().stream()
                    .filter(s -> s != null && !s.isBlank())
                    .collect(Collectors.joining(" "))
                : "";

        String skillsFolded = VietnameseTextNormalizer.fold((rawSkillsWithDesc + " " + requiredSkillsJoined).trim());
        String skillsCompact = VietnameseTextNormalizer.compact((rawSkillNamesOnly + " " + requiredSkillsJoined).trim());

        List<JobPostSpecialization> specs = postSpecializationRepository.findByJobPost_IdOrderBySpecialization_NameAsc(jobId);
        String rawSpecs = specs.stream()
                .map(s -> s.getSpecialization() != null ? s.getSpecialization().getName() : "")
                .collect(Collectors.joining(" "));
        String specsFolded = VietnameseTextNormalizer.fold(rawSpecs);

        List<JobDetail> details = jobDetailRepository.findByJobPost_IdOrderByIdAsc(jobId);
        String rawDetails = details.stream()
                .map(d -> (d.getTitle() != null ? d.getTitle() : "") + " "
                        + (d.getContent() != null ? d.getContent() : ""))
                .collect(Collectors.joining(" "));
        String eduReq = jp.getEducationalRequirement() != null ? jp.getEducationalRequirement() : "";
        String detailsFolded = VietnameseTextNormalizer.fold(rawDetails + " " + eduReq);

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("jobPostId", jobId)
                .addValue("titleFolded", titleFolded)
                .addValue("titleCompact", titleCompact)
                .addValue("categoryFolded", categoryFolded)
                .addValue("categoryCompact", categoryCompact)
                .addValue("skillsFolded", skillsFolded)
                .addValue("skillsCompact", skillsCompact)
                .addValue("specializationsFolded", specsFolded)
                .addValue("companyFolded", companyFolded)
                .addValue("detailsFolded", detailsFolded);

        jdbcTemplate.update(UPSERT_SQL, params);
    }

    @Transactional
    public void deleteByJobPostId(Long jobPostId) {
        if (jobPostId == null) {
            return;
        }
        jdbcTemplate.update(
                "DELETE FROM job_post_search_docs WHERE job_post_id = :jobPostId",
                new MapSqlParameterSource("jobPostId", jobPostId)
        );
    }
}
