package com.kiemjob.backend.service.cvparser;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Đánh giá điểm chất lượng CV (0 - 100) và sinh danh sách gợi ý cải thiện:
 * - Thông tin liên hệ (15đ) - lấy họ tên từ bảng candidates, regex kiểm tra email/sđt.
 * - Kỹ năng chuyên môn (25đ).
 * - Kinh nghiệm làm việc & số liệu dự án (30đ).
 * - Học vấn & Bằng cấp (15đ).
 * - Độ dài & Cấu trúc trình bày (15đ).
 */
public class RuleBasedScoringEngine {

    public record ScoringResult(
            BigDecimal qualityScore,
            String suggestions,
            int skillScore,
            int experienceScore,
            int educationScore,
            int formatScore
    ) {}

    // Regex phát hiện số liệu định lượng thực sự (%, tiền tệ/đơn vị k/m/triệu/tỷ, cụm tăng/giảm %)
    private static final Pattern QUANTITATIVE_METRICS_PATTERN = Pattern.compile(
            "(?i)(?:[0-9]+(?:[\\.,][0-9]+)?\\s*%|(?<![\\p{L}\\p{N}])[0-9]+(?:[\\.,][0-9]+)?\\s*(?:k|m|triệu|tỷ|usd|\\$)(?![\\p{L}\\p{N}])|(?:tăng|giảm|cải\\s*thiện|đạt|tiết\\s*kiệm)\\s+(?:hơn\\s+)?[0-9]+(?:[\\.,][0-9]+)?\\s*%)"
    );

    private static final Pattern DIACRITICS_PATTERN = Pattern.compile("\\p{M}+");

    // Regex kiểm tra email và số điện thoại
    private static final Pattern EMAIL_PATTERN = Pattern.compile("(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<![0-9a-zA-Z])(?:\\+84|84|0)(?:[.\\s-]?[0-9]){8,10}(?![0-9a-zA-Z])");

    public static ScoringResult evaluateCv(
            String fullText,
            String candidateFullName,
            List<String> skills,
            Double yearsExperience,
            String educationLevel
    ) {
        if (fullText == null || fullText.isBlank()) {
            return new ScoringResult(BigDecimal.ZERO, "Nội dung CV trống.", 0, 0, 0, 0);
        }

        List<String> suggestionList = new ArrayList<>();

        // 1. Thông tin liên hệ (Tối đa 15 điểm)
        int contactScore = 0;
        if (isNamePresentInText(candidateFullName, fullText)) {
            contactScore += 5;
        }
        if (EMAIL_PATTERN.matcher(fullText).find()) {
            contactScore += 5;
        } else {
            suggestionList.add("Nên bổ sung địa chỉ Email chuyên nghiệp để nhà tuyển dụng dễ dàng liên hệ.");
        }
        if (PHONE_PATTERN.matcher(fullText).find()) {
            contactScore += 5;
        } else {
            suggestionList.add("Nên bổ sung số điện thoại liên lạc rõ ràng ở đầu CV.");
        }

        // 2. Kỹ năng chuyên môn (Tối đa 25 điểm)
        int skillScore = 0;
        int skillCount = (skills != null) ? skills.size() : 0;
        if (skillCount >= 8) {
            skillScore = 25;
        } else if (skillCount >= 4) {
            skillScore = 20;
        } else if (skillCount >= 1) {
            skillScore = 12;
            suggestionList.add("Nên bổ sung thêm các công nghệ, công cụ và kỹ năng chuyên môn chi tiết hơn (hiện có " + skillCount + " kỹ năng).");
        } else {
            skillScore = 5;
            suggestionList.add("CV chưa làm nổi bật các kỹ năng chuyên môn. Hãy tạo một mục 'Kỹ năng' riêng biệt.");
        }

        // 3. Kinh nghiệm làm việc & số liệu định lượng (Tối đa 30 điểm)
        int expScore = 0;
        boolean hasMetrics = QUANTITATIVE_METRICS_PATTERN.matcher(fullText).find();
        if (yearsExperience != null && yearsExperience >= 3.0) {
            expScore += 20;
        } else if (yearsExperience != null && yearsExperience >= 1.0) {
            expScore += 15;
        } else if (yearsExperience != null && yearsExperience > 0.0) {
            expScore += 10;
        } else {
            expScore += 5;
            suggestionList.add("Nên trình bày rõ các dự án thực tế, đồ án tốt nghiệp hoặc thời gian thực tập đã tham gia.");
        }

        if (hasMetrics) {
            expScore += 10;
        } else {
            suggestionList.add("Nên bổ sung thêm số liệu định lượng thành tích (ví dụ: % tăng trưởng, số lượng dự án, quy mô hệ thống).");
        }
        expScore = Math.min(30, expScore);

        // 4. Học vấn & Bằng cấp (Tối đa 15 điểm)
        int eduScore = 0;
        int eduRank = EducationParser.getEducationRank(educationLevel);
        if (eduRank >= 3) { // Đại học trở lên
            eduScore = 15;
        } else if (eduRank >= 1) { // Cao đẳng, trung cấp
            eduScore = 10;
        } else {
            eduScore = 5;
            suggestionList.add("Nên bổ sung chi tiết thông tin trường đào tạo, chuyên ngành và năm tốt nghiệp.");
        }

        // 5. Cấu trúc trình bày & Độ dài (Tối đa 15 điểm)
        int formatScore = 0;
        int wordCount = fullText.trim().split("\\s+").length;
        if (wordCount >= 200 && wordCount <= 2500) {
            formatScore = 15;
        } else if (wordCount > 50) {
            formatScore = 10;
            if (wordCount < 200) {
                suggestionList.add("Nội dung CV còn khá ngắn. Bạn nên mô tả kỹ hơn trách nhiệm và công việc đã làm.");
            }
        } else {
            formatScore = 5;
            suggestionList.add("Nội dung CV quá ngắn hoặc không đầy đủ.");
        }

        int totalRaw = contactScore + skillScore + expScore + eduScore + formatScore;
        int totalScore = Math.max(0, Math.min(100, totalRaw));

        String suggestionsText = String.join("\n• ", suggestionList);
        if (!suggestionsText.isBlank()) {
            suggestionsText = "• " + suggestionsText;
        } else {
            suggestionsText = "Hồ sơ của bạn đã được trình bày rất đầy đủ, chuyên nghiệp và có cấu trúc rõ ràng.";
        }

        return new ScoringResult(
                BigDecimal.valueOf(totalScore),
                suggestionsText,
                skillScore,
                expScore,
                eduScore,
                formatScore
        );
    }

    private static boolean isNamePresentInText(String candidateFullName, String fullText) {
        if (candidateFullName == null || candidateFullName.isBlank() || fullText == null || fullText.isBlank()) {
            return false;
        }
        String normName = stripAccents(candidateFullName).replaceAll("\\s+", " ").trim();
        if (normName.isEmpty()) {
            return false;
        }
        String normText = stripAccents(fullText).replaceAll("\\s+", " ");
        return normText.contains(normName);
    }

    private static String stripAccents(String input) {
        String nfc = Normalizer.normalize(input, Normalizer.Form.NFC);
        String nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD);
        return DIACRITICS_PATTERN.matcher(nfd).replaceAll("")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT);
    }
}
