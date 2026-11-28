package com.kiemjob.backend.service.cvparser;

import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trích xuất và tính toán số năm kinh nghiệm từ nội dung CV:
 * - Hỗ trợ đa dạng định dạng ngày tháng: MM/YYYY, MM-YYYY, MM.YYYY, T3/2021, Jan 2020, 2020 - nay...
 * - Ưu tiên bóc tách trong mục "Kinh nghiệm làm việc / Work Experience".
 * - Tự động hợp nhất các khoảng thời gian làm việc song song/chồng lấn để tránh tính trùng.
 * - Hạn chế trần tối đa 40.0 năm và tối thiểu 0.0 năm.
 */
public class ExperienceParser {

    public record ExperienceResult(Double yearsExperience, boolean isHighConfidence, String experienceSectionText) {}

    private static final Pattern EXPERIENCE_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:\\d+[\\.\\)]\\s*)?(?:kinh\\s*nghiệm(?:\\s*làm\\s*việc)?|kinh\\s*nghiem|work\\s*experience|professional\\s*experience|employment\\s*history|kinh\\s*nghiệm\\s*chuyên\\s*môn)[ \\t:\\r]*$"
    );

    private static final Pattern NEXT_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:\\d+[\\.\\)]\\s*)?(?:học\\s*vấn|hoc\\s*van|education|kỹ\\s*năng|skills|dự\\s*án|projects|chứng\\s*chỉ|certifications|hoạt\\s*động|activities|giải\\s*thưởng|awards|người\\s*tham\\s*chiếu|references)[ \\t:\\r]*$"
    );

    // Regex nhận diện câu tường thuật số năm kinh nghiệm trực tiếp
    private static final Pattern DIRECT_YEARS_PATTERN = Pattern.compile(
            "(?i)(?:có|khoảng|hơn|được|tổng)?\\s*([0-9]+(?:[\\.,][0-9]+)?)\\s*(?:năm|\\+?\\s*years?)\\s*(?:kinh\\s*nghiệm|kinh\\s*nghiem|experience)"
    );

    // Regex các biến thể tháng: 01, 1, T1, T01, Tháng 1, Jan, January...
    private static final String MONTH_PATTERN =
            "(?:0?[1-9]|1[0-2]|T(?:0?[1-9]|1[0-2])|Tháng\\s*(?:0?[1-9]|1[0-2])|Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)";

    // Regex dải ngày tháng đầy đủ: (Tháng/Năm) - (Tháng/Năm hoặc Hiện tại)
    private static final Pattern DATE_RANGE_PATTERN = Pattern.compile(
            "(?i)(?:từ\\s*)?(" + MONTH_PATTERN + ")[\\/\\-\\.\\s]+(20\\d{2}|19\\d{2})\\s*(?:-|–|—|đến|to|\\/)\\s*(?:(" + MONTH_PATTERN + ")[\\/\\-\\.\\s]+(20\\d{2}|19\\d{2})|nay|hiện\\s*tại|hien\\s*tai|present|now|current)"
    );

    // Regex dải chỉ có năm: 2020 - 2023 hoặc 2021 - nay
    private static final Pattern YEAR_RANGE_PATTERN = Pattern.compile(
            "(?i)(?:từ\\s*)?(20\\d{2}|19\\d{2})\\s*(?:-|–|—|đến|to)\\s*(20\\d{2}|19\\d{2}|nay|hiện\\s*tại|hien\\s*tai|present|now|current)"
    );

    public static ExperienceResult parseExperience(String rawFullText) {
        if (rawFullText == null || rawFullText.isBlank()) {
            return new ExperienceResult(0.0, false, "");
        }
        String fullText = java.text.Normalizer.normalize(rawFullText, java.text.Normalizer.Form.NFC)
                .replace("\r\n", "\n")
                .replace("\r", "\n");

        // 1. Trích xuất mục Kinh nghiệm làm việc nếu có
        String sectionText = extractExperienceSection(fullText);
        boolean highConfidence = !sectionText.isBlank();
        String targetText = highConfidence ? sectionText : fullText;

        // 2. Tìm kiếm các khoảng thời gian làm việc (Intervals)
        List<int[]> intervals = new ArrayList<>();
        int currentYear = LocalDate.now().getYear();
        int currentMonth = LocalDate.now().getMonthValue();
        int currentTotalMonths = currentYear * 12 + currentMonth;

        // Quét dạng Tháng/Năm - Tháng/Năm
        Matcher rangeMatcher = DATE_RANGE_PATTERN.matcher(targetText);
        while (rangeMatcher.find()) {
            int startMonth = parseMonth(rangeMatcher.group(1));
            int startYear = Integer.parseInt(rangeMatcher.group(2));
            int startTotal = startYear * 12 + startMonth;

            int endTotal;
            String endYearStr = rangeMatcher.group(4);
            if (endYearStr != null) {
                int endMonth = parseMonth(rangeMatcher.group(3));
                int endYear = Integer.parseInt(endYearStr);
                endTotal = endYear * 12 + endMonth;
            } else {
                // "nay", "hiện tại", "present"
                endTotal = currentTotalMonths;
            }

            if (startTotal <= endTotal && startYear >= 1980 && endTotal <= currentTotalMonths + 12) {
                intervals.add(new int[]{startTotal, endTotal});
            }
        }

        // Quét dạng Năm - Năm (chỉ quét nếu chưa có khoảng tháng rõ ràng hoặc trong section)
        if (intervals.isEmpty()) {
            Matcher yearMatcher = YEAR_RANGE_PATTERN.matcher(targetText);
            while (yearMatcher.find()) {
                int startYear = Integer.parseInt(yearMatcher.group(1));
                int startTotal = startYear * 12 + 1; // Mặc định tháng 1

                int endTotal;
                String endYearStr = yearMatcher.group(2);
                if (endYearStr.matches("(?i)nay|hiện\\s*tại|hien\\s*tai|present|now|current")) {
                    endTotal = currentTotalMonths;
                } else {
                    int endYear = Integer.parseInt(endYearStr);
                    endTotal = endYear * 12 + 12; // Mặc định hết tháng 12
                }

                if (startTotal <= endTotal && startYear >= 1980 && endTotal <= currentTotalMonths + 12) {
                    intervals.add(new int[]{startTotal, endTotal});
                }
            }
        }

        // 3. Nếu tìm thấy các khoảng thời gian, gộp lại các khoảng trùng nhau
        Double calculatedYears = null;
        if (!intervals.isEmpty()) {
            int mergedMonths = mergeAndCalculateMonths(intervals);
            calculatedYears = Math.round((mergedMonths / 12.0) * 10.0) / 10.0;
        }

        // 4. Quét câu tường thuật số năm kinh nghiệm trực tiếp
        Matcher directMatcher = DIRECT_YEARS_PATTERN.matcher(targetText);
        Double directYears = null;
        if (directMatcher.find()) {
            try {
                String valStr = directMatcher.group(1).replace(',', '.');
                directYears = Double.parseDouble(valStr);
            } catch (Exception ignored) {}
        }

        // Quyết định số năm cuối cùng
        double finalYears = 0.0;
        if (calculatedYears != null && calculatedYears > 0.0) {
            finalYears = calculatedYears;
        } else if (directYears != null && directYears > 0.0) {
            finalYears = directYears;
        }

        // Giới hạn trong khoảng [0.0, 40.0]
        finalYears = Math.max(0.0, Math.min(40.0, finalYears));

        return new ExperienceResult(finalYears, highConfidence, sectionText);
    }

    private static String extractExperienceSection(String fullText) {
        Matcher startMatcher = EXPERIENCE_SECTION_HEADER.matcher(fullText);
        if (!startMatcher.find()) {
            return "";
        }

        int startIndex = startMatcher.end();
        String sub = fullText.substring(startIndex);
        Matcher endMatcher = NEXT_SECTION_HEADER.matcher(sub);

        if (endMatcher.find()) {
            return sub.substring(0, endMatcher.start()).trim();
        } else {
            // Lấy tối đa 2000 ký tự sau tiêu đề kinh nghiệm nếu không thấy tiêu đề tiếp theo
            return sub.substring(0, Math.min(2000, sub.length())).trim();
        }
    }

    private static int parseMonth(String monthStr) {
        if (monthStr == null) return 1;
        String m = monthStr.trim().toLowerCase();
        if (m.startsWith("t") && m.length() > 1 && Character.isDigit(m.charAt(1))) {
            return Integer.parseInt(m.substring(1));
        }
        if (m.startsWith("tháng")) {
            String digits = m.replaceAll("[^0-9]", "");
            if (!digits.isBlank()) return Integer.parseInt(digits);
        }
        if (m.startsWith("jan")) return 1;
        if (m.startsWith("feb")) return 2;
        if (m.startsWith("mar")) return 3;
        if (m.startsWith("apr")) return 4;
        if (m.startsWith("may")) return 5;
        if (m.startsWith("jun")) return 6;
        if (m.startsWith("jul")) return 7;
        if (m.startsWith("aug")) return 8;
        if (m.startsWith("sep")) return 9;
        if (m.startsWith("oct")) return 10;
        if (m.startsWith("nov")) return 11;
        if (m.startsWith("dec")) return 12;

        try {
            return Integer.parseInt(m);
        } catch (Exception e) {
            return 1;
        }
    }

    /**
     * Thuật toán hợp nhất các khoảng thời gian làm việc bị trùng lặp.
     */
    private static int mergeAndCalculateMonths(List<int[]> intervals) {
        if (intervals.isEmpty()) return 0;

        // Sắp xếp theo startMonth tăng dần
        intervals.sort(Comparator.comparingInt(a -> a[0]));

        List<int[]> merged = new ArrayList<>();
        int[] current = intervals.get(0);

        for (int i = 1; i < intervals.size(); i++) {
            int[] next = intervals.get(i);
            if (next[0] <= current[1]) {
                // Trùng lặp hoặc nối tiếp: mở rộng điểm kết thúc
                current[1] = Math.max(current[1], next[1]);
            } else {
                merged.add(current);
                current = next;
            }
        }
        merged.add(current);

        int totalMonths = 0;
        for (int[] inv : merged) {
            totalMonths += Math.max(1, inv[1] - inv[0]);
        }
        return totalMonths;
    }
}
