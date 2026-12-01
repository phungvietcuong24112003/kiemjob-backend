package com.kiemjob.backend.service.cvparser;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phân tích và nhận diện trình độ học vấn từ CV:
 * - Ưu tiên quét trong mục "Học vấn / Education / Bằng cấp".
 * - Bỏ qua các từ khóa nhiễu như "Software Engineer" (chức danh) khi không nằm trong mục học vấn.
 * - Phân cấp chuẩn hóa: tien_si > thac_si > dai_hoc > cao_dang > trung_cap > khac.
 */
public class EducationParser {

    private static final Pattern EDUCATION_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:===+[ \\t]*)?(?:\\d+[\\.\\)]\\s*)?(?:học\\s*vấn|hoc\\s*van|education|trình\\s*độ\\s*học\\s*vấn|bằng\\s*cấp|quá\\s*trình\\s*đào\\s*tạo|academic\\s*background)(?:\\s*\\([^)\\n]*\\))?[ \\t]*(?:===+)?[ \\t]*:?[ \\t]*"
    );

    private static final Pattern NEXT_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:===+[ \\t]*)?(?:\\d+[\\.\\)]\\s*)?(?:kinh\\s*nghiệm(?:\\s*làm\\s*việc)?|experience|kỹ\\s*năng|skills|dự\\s*án|projects|chứng\\s*chỉ|certifications|hoạt\\s*động|activities|giải\\s*thưởng|awards|sở\\s*thích|hobbies|thông\\s*tin|mục\\s*tiêu|người\\s*tham\\s*chiếu|references)(?:\\s*\\([^)\\n]*\\))?[ \\t]*(?:===+)?[ \\t]*:?[ \\t]*$"
    );

    // Regex phân cấp bằng cấp với ranh giới từ Unicode chặt chẽ (viết tắt phân biệt hoa/thường)
    private static final Pattern TIEN_SI_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:tiến\\s*sĩ|tien\\s*si|(?-i:Ph\\.?D)|doctorate|doctor\\s*of\\s*philosophy)(?![\\p{L}\\p{N}])"
    );

    private static final Pattern THAC_SI_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:thạc\\s*sĩ|thac\\s*si|cao\\s*học|cao\\s*hoc|master(?:'s|\\s+of|\\s+degree|\\s+in)|(?-i:MBA|M\\.?Sc))(?![\\p{L}\\p{N}])"
    );

    private static final Pattern DAI_HOC_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:đại\\s*học|dai\\s*hoc|học\\s*viện|hoc\\s*vien|cử\\s*nhân|cu\\s*nhan|bachelor(?:'s)?(?:\\s+degree|\\s+of|\\s+in)?|(?-i:B\\.?Sc)|tốt\\s*nghiệp\\s*kỹ\\s*sư|bằng\\s*kỹ\\s*sư)(?![\\p{L}\\p{N}])"
    );

    private static final Pattern IN_SECTION_DAI_HOC_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:kỹ\\s*sư|ky\\s*su|university|đh)(?![\\p{L}\\p{N}])"
    );

    private static final Pattern CAO_DANG_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:cao\\s*đẳng|cao\\s*dang|associate(?:'s)?(?:\\s*degree)?|junior\\s*college)(?![\\p{L}\\p{N}])"
    );

    private static final Pattern TRUNG_CAP_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:trung\\s*cấp|trung\\s*cap|vocational|trung\\s*học\\s*chuyên\\s*nghiệp)(?![\\p{L}\\p{N}])"
    );

    public static String parseEducation(String rawFullText) {
        if (rawFullText == null || rawFullText.isBlank()) {
            return "khac";
        }
        String fullText = java.text.Normalizer.normalize(rawFullText, java.text.Normalizer.Form.NFC)
                .replace("\r\n", "\n")
                .replace("\r", "\n");

        // 1. Quét trong mục Học vấn chuyên biệt nếu có
        String sectionText = extractEducationSection(fullText);
        if (!sectionText.isBlank()) {
            String fromSection = matchEducationLevel(sectionText, true);
            if (!"khac".equals(fromSection)) {
                return fromSection;
            }
        }

        // 2. Fallback quét toàn văn với quy tắc nghiêm ngặt
        return matchEducationLevel(fullText, false);
    }

    private static String extractEducationSection(String fullText) {
        Matcher startMatcher = EDUCATION_SECTION_HEADER.matcher(fullText);
        if (!startMatcher.find()) {
            return "";
        }

        int startIndex = startMatcher.end();
        String sub = fullText.substring(startIndex);
        Matcher endMatcher = NEXT_SECTION_HEADER.matcher(sub);

        if (endMatcher.find()) {
            return sub.substring(0, endMatcher.start()).trim();
        } else {
            return sub.substring(0, Math.min(1500, sub.length())).trim();
        }
    }

    private static String matchEducationLevel(String text, boolean inSection) {
        if (TIEN_SI_PATTERN.matcher(text).find()) {
            return "tien_si";
        }
        if (THAC_SI_PATTERN.matcher(text).find()) {
            return "thac_si";
        }
        if (DAI_HOC_PATTERN.matcher(text).find()) {
            return "dai_hoc";
        }

        // Nếu nằm trong mục học vấn và có từ "kỹ sư" hoặc "university", công nhận đại học
        if (inSection && IN_SECTION_DAI_HOC_PATTERN.matcher(text).find()) {
            return "dai_hoc";
        }

        if (CAO_DANG_PATTERN.matcher(text).find()) {
            return "cao_dang";
        }
        if (TRUNG_CAP_PATTERN.matcher(text).find()) {
            return "trung_cap";
        }

        return "khac";
    }

    /**
     * Bậc học theo thang điểm số học: Tiến sĩ (5) > Thạc sĩ (4) > Đại học (3) > Cao đẳng (2) > Trung cấp (1) > Khác (0).
     */
    public static int getEducationRank(String level) {
        if (level == null) return 0;
        return switch (level.toLowerCase(Locale.ROOT).trim()) {
            case "tien_si" -> 5;
            case "thac_si" -> 4;
            case "dai_hoc" -> 3;
            case "cao_dang" -> 2;
            case "trung_cap" -> 1;
            default -> 0;
        };
    }

    public static String getEducationDisplayName(String level) {
        if (level == null) return "Chưa xác định";
        return switch (level.toLowerCase(Locale.ROOT).trim()) {
            case "tien_si" -> "Tiến sĩ";
            case "thac_si" -> "Thạc sĩ";
            case "dai_hoc" -> "Đại học";
            case "cao_dang" -> "Cao đẳng";
            case "trung_cap" -> "Trung cấp";
            default -> "Khác";
        };
    }
}
