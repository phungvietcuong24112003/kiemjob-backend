package com.kiemjob.backend.service.cvparser;

import java.math.BigDecimal;
import java.util.*;

/**
 * Thuật toán tính điểm phù hợp (Weighted Matching Algorithm):
 * - Trọng số: Skill 40%, Experience 30%, Title 15%, Education 10%, Location 5%.
 * - Chuẩn hóa trọng số động (Dynamic Weight Normalization) theo tiêu chí thực tế mà nhà tuyển dụng chọn.
 * - LƯU Ý KỸ THUẬT: Ứng viên vượt quá số năm kinh nghiệm yêu cầu chỉ đạt tối đa điểm thành phần (1.0),
 *   tuyệt đối KHÔNG được cộng điểm thưởng vượt trần.
 * - Sinh chuỗi reason minh bạch, rõ ràng, giúp nhà tuyển dụng nắm bắt ngay lý do đề xuất.
 */
public class WeightedMatchingService {

    public static final double WEIGHT_SKILL = 0.40;
    public static final double WEIGHT_EXP = 0.30;
    public static final double WEIGHT_TITLE = 0.15;
    public static final double WEIGHT_EDU = 0.10;
    public static final double WEIGHT_LOC = 0.05;

    public record MatchResult(
            int matchScore,
            List<String> matchedSkills,
            String reason
    ) {}

    /**
     * Tính điểm phù hợp giữa CV ứng viên và các tiêu chí tuyển dụng (giữ nguyên tương thích ngược).
     */
    public static MatchResult calculateMatch(
            // Tiêu chí nhà tuyển dụng yêu cầu
            List<String> requestedSkills,
            Double requestedMinYears,
            String requestedTitle,
            String requestedEduLevel,
            String requestedLocation,
            // Dữ liệu ứng viên từ CV
            List<String> cvSkills,
            Double cvYears,
            List<String> cvTitles,
            String cvHeadline,
            String cvEduLevel,
            String cvLocation,
            BigDecimal cvQualityScore
    ) {
        return calculateMatch(
                requestedSkills,
                null,
                requestedMinYears,
                requestedTitle,
                requestedEduLevel,
                requestedLocation,
                cvSkills,
                cvYears,
                cvTitles,
                cvHeadline,
                cvEduLevel,
                cvLocation,
                cvQualityScore
        );
    }

    /**
     * Overload hỗ trợ thêm preferredSkills (chỉ cộng điểm thưởng ranking, không lọc loại CV).
     */
    public static MatchResult calculateMatch(
            List<String> requestedSkills,
            List<String> preferredSkills,
            Double requestedMinYears,
            String requestedTitle,
            String requestedEduLevel,
            String requestedLocation,
            List<String> cvSkills,
            Double cvYears,
            List<String> cvTitles,
            String cvHeadline,
            String cvEduLevel,
            String cvLocation,
            BigDecimal cvQualityScore
    ) {
        // Chuẩn hóa kỹ năng yêu cầu bằng từ điển đồng nghĩa
        List<String> normReqSkills = SkillDictionary.normalizeSkills(requestedSkills);

        boolean hasSkillFilter = !normReqSkills.isEmpty();
        boolean hasExpFilter = requestedMinYears != null && requestedMinYears > 0.0;
        boolean hasTitleFilter = requestedTitle != null && !requestedTitle.isBlank();
        boolean hasEduFilter = requestedEduLevel != null && !requestedEduLevel.isBlank() && !"khac".equalsIgnoreCase(requestedEduLevel);
        boolean hasLocFilter = requestedLocation != null && !requestedLocation.isBlank();

        // Nếu nhà tuyển dụng KHÔNG chọn bất kỳ tiêu chí nào: matchScore = quality_score
        if (!hasSkillFilter && !hasExpFilter && !hasTitleFilter && !hasEduFilter && !hasLocFilter) {
            int fallbackScore = (cvQualityScore != null) ? cvQualityScore.intValue() : 0;
            return new MatchResult(
                    fallbackScore,
                    Collections.emptyList(),
                    "Xếp hạng theo điểm chất lượng hồ sơ (nhà tuyển dụng chưa chọn tiêu chí lọc cụ thể)."
            );
        }

        double totalActiveWeight = 0.0;
        double weightedSum = 0.0;
        List<String> reasonParts = new ArrayList<>();

        // 1. Kỹ năng (Trọng số 40%)
        List<String> matchedSkills = new ArrayList<>();
        if (hasSkillFilter) {
            totalActiveWeight += WEIGHT_SKILL;
            Set<String> candidateSkillSet = new HashSet<>();
            if (cvSkills != null) {
                for (String s : cvSkills) {
                    candidateSkillSet.add(SkillDictionary.normalizeSkill(s));
                }
            }

            for (String req : normReqSkills) {
                if (candidateSkillSet.contains(req)) {
                    matchedSkills.add(req);
                }
            }

            double skillRatio = (double) matchedSkills.size() / normReqSkills.size();
            weightedSum += skillRatio * WEIGHT_SKILL;

            reasonParts.add("Khớp " + matchedSkills.size() + "/" + normReqSkills.size() + " kỹ năng yêu cầu (" + String.join(", ", matchedSkills) + ")");
        }

        // 2. Kinh nghiệm (Trọng số 30%)
        if (hasExpFilter) {
            totalActiveWeight += WEIGHT_EXP;
            double actualCvYears = (cvYears != null) ? cvYears : 0.0;

            // LƯU Ý KỸ THUẬT: Ứng viên vượt quá số năm kinh nghiệm yêu cầu chỉ đạt tối đa điểm thành phần (1.0),
            // tuyệt đối không được cộng điểm thưởng vượt trần.
            double expRatio;
            if (actualCvYears >= requestedMinYears) {
                expRatio = 1.0;
                reasonParts.add("Kinh nghiệm " + actualCvYears + " năm đáp ứng yêu cầu tối thiểu (" + requestedMinYears + " năm)");
            } else {
                expRatio = Math.max(0.0, actualCvYears / requestedMinYears);
                reasonParts.add("Kinh nghiệm " + actualCvYears + " năm (thấp hơn yêu cầu " + requestedMinYears + " năm)");
            }
            weightedSum += expRatio * WEIGHT_EXP;
        }

        // 3. Chức danh (Trọng số 15%)
        if (hasTitleFilter) {
            totalActiveWeight += WEIGHT_TITLE;
            double titleScore = JobTitleParser.calculateTitleMatchScore(requestedTitle, cvTitles, cvHeadline);
            weightedSum += titleScore * WEIGHT_TITLE;

            if (titleScore >= 0.9) {
                reasonParts.add("Đúng chức danh '" + requestedTitle + "'");
            } else if (titleScore >= 0.6) {
                reasonParts.add("Chức danh tương đương '" + requestedTitle + "'");
            } else if (titleScore >= 0.3) {
                reasonParts.add("Chức danh có từ khóa liên quan '" + requestedTitle + "'");
            }
        }

        // 4. Học vấn (Trọng số 10%)
        if (hasEduFilter) {
            totalActiveWeight += WEIGHT_EDU;
            int reqRank = EducationParser.getEducationRank(requestedEduLevel);
            int cvRank = EducationParser.getEducationRank(cvEduLevel);

            double eduRatio;
            if (cvRank >= reqRank) {
                eduRatio = 1.0;
                reasonParts.add("Trình độ học vấn " + EducationParser.getEducationDisplayName(cvEduLevel) + " đạt yêu cầu");
            } else if (cvRank == reqRank - 1) {
                eduRatio = 0.5;
                reasonParts.add("Trình độ học vấn " + EducationParser.getEducationDisplayName(cvEduLevel) + " (tiệm cận)");
            } else {
                eduRatio = 0.0;
            }
            weightedSum += eduRatio * WEIGHT_EDU;
        }

        // 5. Địa điểm (Trọng số 5%) - khi có đánh giá tiêu chí địa điểm
        if (hasLocFilter) {
            totalActiveWeight += WEIGHT_LOC;
            boolean locMatched = false;
            if (cvLocation != null && !cvLocation.isBlank()) {
                String cvLocClean = cvLocation.trim().toLowerCase();
                String reqLocClean = requestedLocation.trim().toLowerCase();
                locMatched = cvLocClean.contains(reqLocClean) || reqLocClean.contains(cvLocClean);
            }

            if (locMatched) {
                weightedSum += 1.0 * WEIGHT_LOC;
                reasonParts.add("Địa điểm phù hợp tại " + requestedLocation);
            }
        }

        // Chuẩn hóa trọng số động về thang điểm 100
        int finalScore = 0;
        if (totalActiveWeight > 0.0) {
            double normalized = (weightedSum / totalActiveWeight) * 100.0;
            finalScore = (int) Math.round(normalized);
            finalScore = Math.max(0, Math.min(100, finalScore));
        }

        // Cộng điểm thưởng cho preferredSkills (tối đa +12 điểm, không trừ điểm nếu thiếu)
        if (preferredSkills != null && !preferredSkills.isEmpty() && cvSkills != null) {
            Set<String> candNormSet = new HashSet<>();
            for (String s : cvSkills) {
                candNormSet.add(SkillDictionary.normalizeSkill(s));
            }
            List<String> matchedPref = new ArrayList<>();
            for (String pref : SkillDictionary.normalizeSkills(preferredSkills)) {
                if (candNormSet.contains(pref)) {
                    matchedPref.add(pref);
                }
            }
            if (!matchedPref.isEmpty()) {
                int bonus = (int) Math.round(12.0 * matchedPref.size() / preferredSkills.size());
                finalScore = Math.min(100, finalScore + Math.max(3, bonus));
                for (String mp : matchedPref) {
                    if (!matchedSkills.contains(mp)) {
                        matchedSkills.add(mp);
                    }
                }
                reasonParts.add("Ưu tiên: có " + String.join(", ", matchedPref));
            }
        }

        String reason = String.join("; ", reasonParts) + ".";
        return new MatchResult(finalScore, matchedSkills, reason);
    }
}
