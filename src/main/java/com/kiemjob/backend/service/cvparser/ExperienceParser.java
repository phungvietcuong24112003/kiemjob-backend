package com.kiemjob.backend.service.cvparser;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trích xuất và tính toán số năm kinh nghiệm từ nội dung CV:
 * - Hỗ trợ đa dạng định dạng ngày tháng: yyyy-MM-dd, dd/MM/yyyy, MM/YYYY, MM-YYYY, MM.YYYY, T3/2021, Jan 2020, 2020 - nay...
 * - Ưu tiên bóc tách trong mục "Kinh nghiệm làm việc / Work Experience".
 * - Khi quét toàn văn sẽ loại trừ mục Học vấn để tránh tính năm học đại học thành kinh nghiệm.
 * - Tự động hợp nhất các khoảng thời gian làm việc song song/chồng lấn (tính inclusive: end - start + 1).
 * - Hạn chế trần tối đa 40.0 năm và tối thiểu 0.0 năm.
 */
public class ExperienceParser {

    public record ExperienceResult(
            Double yearsExperience,
            boolean isHighConfidence,
            String experienceSectionText,
            boolean found
    ) {
        public ExperienceResult(Double yearsExperience, boolean isHighConfidence, String experienceSectionText) {
            this(yearsExperience, isHighConfidence, experienceSectionText, yearsExperience != null && yearsExperience > 0.0);
        }
    }

    private static final Pattern EXPERIENCE_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:===+[ \\t]*)?(?:\\d+[\\.\\)]\\s*)?(?:kinh\\s*nghiệm(?:\\s*(?:làm\\s*việc|chuyên\\s*môn))?|kinh\\s*nghiem|quá\\s*trình\\s*(?:làm\\s*việc|công\\s*tác)|work\\s*experience|professional\\s*experience|employment\\s*history|work\\s*history|experience)(?:\\s*\\([^)\\n]*\\))?[ \\t]*(?:===+)?[ \\t]*:?[ \\t]*$"
    );

    private static final Pattern EDUCATION_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:===+[ \\t]*)?(?:\\d+[\\.\\)]\\s*)?(?:học\\s*vấn|hoc\\s*van|education|trình\\s*độ\\s*học\\s*vấn|bằng\\s*cấp|quá\\s*trình\\s*đào\\s*tạo|academic\\s*background)(?:\\s*\\([^)\\n]*\\))?[ \\t]*(?:===+)?[ \\t]*:?[ \\t]*"
    );

    private static final Pattern NEXT_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:===+[ \\t]*)?(?:\\d+[\\.\\)]\\s*)?(?:học\\s*vấn|hoc\\s*van|education|kỹ\\s*năng|skills?|dự\\s*án|projects?|chứng\\s*chỉ|certifications?|hoạt\\s*động|activities|giải\\s*thưởng|awards|sở\\s*thích|hobbies|interests|mục\\s*tiêu(?:\\s*nghề\\s*nghiệp)?|objective|thông\\s*tin(?:\\s*cá\\s*nhân)?|người\\s*tham\\s*chiếu|references)(?:\\s*\\([^)\\n]*\\))?[ \\t]*(?:===+)?[ \\t]*:?[ \\t]*$"
    );

    // Regex nhận diện câu tường thuật số năm kinh nghiệm trực tiếp
    private static final Pattern DIRECT_YEARS_PATTERN = Pattern.compile(
            "(?i)(?:có|khoảng|hơn|được|tổng)?\\s*([0-9]+(?:[\\.,][0-9]+)?)\\s*(?:năm|\\+?\\s*years?)\\s*(?:kinh\\s*nghiệm|kinh\\s*nghiem|experience)"
    );

    private static final String PRESENT_TOKEN = "(?:nay|hiện\\s*tại|hien\\s*tai|present|now|current)";

    // Đặt 1[0-2] trước 0?[1-9] để tránh "12" bị khớp nhầm thành "1"
    private static final String MONTH_PATTERN =
            "(?<![\\p{L}\\p{N}])(?:T(?:1[0-2]|0?[1-9])|Tháng\\s*(?:1[0-2]|0?[1-9])|1[0-2]|0?[1-9]|(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)(?![\\p{L}\\p{N}]))";

    // Định dạng đầy đủ ISO yyyy-MM-dd hoặc dd/MM/yyyy
    private static final Pattern FULL_DATE_RANGE_PATTERN = Pattern.compile(
            "(?i)(?:từ\\s*)?(?:((?:20\\d{2}|19\\d{2}))[-/](1[0-2]|0?[1-9])[-/](?:3[01]|[12]\\d|0?[1-9])|(?:3[01]|[12]\\d|0?[1-9])[-/](1[0-2]|0?[1-9])[-/]((20\\d{2}|19\\d{2})))\\s*(?:-|–|—|đến|to)\\s*(?:((?:20\\d{2}|19\\d{2}))[-/](1[0-2]|0?[1-9])[-/](?:3[01]|[12]\\d|0?[1-9])|(?:3[01]|[12]\\d|0?[1-9])[-/](1[0-2]|0?[1-9])[-/]((20\\d{2}|19\\d{2}))|" + PRESENT_TOKEN + ")"
    );

    // Regex dải ngày tháng: (Tháng/Năm) - (Tháng/Năm hoặc Hiện tại)
    private static final Pattern DATE_RANGE_PATTERN = Pattern.compile(
            "(?i)(?:từ\\s*)?(" + MONTH_PATTERN + ")[\\/\\-\\.\\s]+(20\\d{2}|19\\d{2})\\s*(?:-|–|—|đến|to|\\/)\\s*(?:(" + MONTH_PATTERN + ")[\\/\\-\\.\\s]+(20\\d{2}|19\\d{2})|" + PRESENT_TOKEN + ")"
    );

    // Regex dải chỉ có năm: 2020 - 2023 hoặc 2021 - nay
    private static final Pattern YEAR_RANGE_PATTERN = Pattern.compile(
            "(?i)(?:từ\\s*)?(20\\d{2}|19\\d{2})\\s*(?:-|–|—|đến|to)\\s*(20\\d{2}|19\\d{2}|" + PRESENT_TOKEN + ")"
    );

    public static ExperienceResult parseExperience(String rawFullText) {
        return parseExperience(rawFullText, Clock.systemDefaultZone());
    }

    public static ExperienceResult parseExperience(String rawFullText, Clock clock) {
        if (rawFullText == null || rawFullText.isBlank()) {
            return new ExperienceResult(0.0, false, "", false);
        }
        String fullText = java.text.Normalizer.normalize(rawFullText, java.text.Normalizer.Form.NFC)
                .replace("\r\n", "\n")
                .replace("\r", "\n");

        // 1. Trích xuất mục Kinh nghiệm làm việc nếu có
        String sectionText = extractExperienceSection(fullText);
        boolean highConfidence = !sectionText.isBlank();
        String targetText = highConfidence ? sectionText : stripEducationSection(fullText);

        // 2. Tìm kiếm các khoảng thời gian làm việc (Intervals)
        List<int[]> intervals = new ArrayList<>();
        List<int[]> matchedSpans = new ArrayList<>();
        LocalDate today = LocalDate.now(clock != null ? clock : Clock.systemDefaultZone());
        int currentYear = today.getYear();
        int currentMonth = today.getMonthValue();
        int currentTotalMonths = currentYear * 12 + currentMonth;

        // 2a. Quét định dạng đầy đủ yyyy-MM-dd hoặc dd/MM/yyyy
        Matcher fullDateMatcher = FULL_DATE_RANGE_PATTERN.matcher(targetText);
        while (fullDateMatcher.find()) {
            int startYear = fullDateMatcher.group(1) != null
                    ? Integer.parseInt(fullDateMatcher.group(1))
                    : Integer.parseInt(fullDateMatcher.group(4));
            int startMonth = fullDateMatcher.group(2) != null
                    ? Integer.parseInt(fullDateMatcher.group(2))
                    : Integer.parseInt(fullDateMatcher.group(3));

            int endTotal;
            if (fullDateMatcher.group(6) != null) {
                int endYear = Integer.parseInt(fullDateMatcher.group(6));
                int endMonth = Integer.parseInt(fullDateMatcher.group(7));
                endTotal = endYear * 12 + endMonth;
            } else if (fullDateMatcher.group(9) != null) {
                int endYear = Integer.parseInt(fullDateMatcher.group(9));
                int endMonth = Integer.parseInt(fullDateMatcher.group(8));
                endTotal = endYear * 12 + endMonth;
            } else {
                endTotal = currentTotalMonths;
            }

            int startTotal = startYear * 12 + startMonth;
            if (startTotal <= endTotal && startYear >= 1980 && endTotal <= currentTotalMonths + 12) {
                intervals.add(new int[]{startTotal, endTotal});
                matchedSpans.add(new int[]{fullDateMatcher.start(), fullDateMatcher.end()});
            }
        }

        // 2b. Quét dạng Tháng/Năm - Tháng/Năm
        Matcher rangeMatcher = DATE_RANGE_PATTERN.matcher(targetText);
        while (rangeMatcher.find()) {
            if (overlapsAnySpan(matchedSpans, rangeMatcher.start(), rangeMatcher.end())) {
                continue;
            }
            int startMonth = parseMonth(rangeMatcher.group(1));
            if (startMonth < 1 || startMonth > 12) continue;

            int startYear = Integer.parseInt(rangeMatcher.group(2));
            int startTotal = startYear * 12 + startMonth;

            int endTotal;
            String endYearStr = rangeMatcher.group(4);
            if (endYearStr != null) {
                int endMonth = parseMonth(rangeMatcher.group(3));
                if (endMonth < 1 || endMonth > 12) continue;
                int endYear = Integer.parseInt(endYearStr);
                endTotal = endYear * 12 + endMonth;
            } else {
                endTotal = currentTotalMonths;
            }

            if (startTotal <= endTotal && startYear >= 1980 && endTotal <= currentTotalMonths + 12) {
                intervals.add(new int[]{startTotal, endTotal});
                matchedSpans.add(new int[]{rangeMatcher.start(), rangeMatcher.end()});
            }
        }

        // 2c. Quét dạng Năm - Năm (chạy song song, loại trừ các vị trí đã khớp ở trên)
        Matcher yearMatcher = YEAR_RANGE_PATTERN.matcher(targetText);
        while (yearMatcher.find()) {
            if (overlapsAnySpan(matchedSpans, yearMatcher.start(), yearMatcher.end())) {
                continue;
            }
            int startYear = Integer.parseInt(yearMatcher.group(1));
            int startTotal = startYear * 12 + 1;

            int endTotal;
            String endYearStr = yearMatcher.group(2);
            if (endYearStr.matches("(?i)" + PRESENT_TOKEN)) {
                endTotal = currentTotalMonths;
            } else {
                int endYear = Integer.parseInt(endYearStr);
                endTotal = endYear * 12 + 12;
            }

            if (startTotal <= endTotal && startYear >= 1980 && endTotal <= currentTotalMonths + 12) {
                intervals.add(new int[]{startTotal, endTotal});
            }
        }

        // 3. Gộp các khoảng thời gian chồng lấn/liền kề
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

        // Quy tắc chọn giá trị cuối cùng: nếu có cả hai và directYears hợp lệ (<= 40), lấy giá trị lớn hơn
        // để tránh bỏ sót kinh nghiệm khi CV chỉ ghi chi tiết vài năm gần nhất nhưng mở đầu ghi tổng kinh nghiệm.
        double finalYears = 0.0;
        boolean found = false;
        if (calculatedYears != null && directYears != null && directYears > 0.0 && directYears <= 40.0) {
            finalYears = Math.max(calculatedYears, directYears);
            found = true;
        } else if (calculatedYears != null) {
            finalYears = calculatedYears;
            found = true;
        } else if (directYears != null && directYears > 0.0) {
            finalYears = directYears;
            found = true;
        }

        finalYears = Math.max(0.0, Math.min(40.0, finalYears));

        return new ExperienceResult(finalYears, highConfidence, sectionText, found);
    }

    private static boolean overlapsAnySpan(List<int[]> spans, int start, int end) {
        for (int[] s : spans) {
            if (start < s[1] && end > s[0]) {
                return true;
            }
        }
        return false;
    }

    private static String stripEducationSection(String fullText) {
        Matcher startMatcher = EDUCATION_SECTION_HEADER.matcher(fullText);
        if (!startMatcher.find()) {
            return fullText;
        }
        int start = startMatcher.start();
        String sub = fullText.substring(startMatcher.end());
        Matcher endMatcher = NEXT_SECTION_HEADER.matcher(sub);
        int end = endMatcher.find()
                ? startMatcher.end() + endMatcher.start()
                : fullText.length();
        return fullText.substring(0, start) + "\n" + fullText.substring(end);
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
            return sub.substring(0, Math.min(2000, sub.length())).trim();
        }
    }

    private static int parseMonth(String monthStr) {
        if (monthStr == null) return -1;
        String m = monthStr.trim().toLowerCase(Locale.ROOT);
        if (m.startsWith("t") && m.length() > 1 && Character.isDigit(m.charAt(1))) {
            try {
                return Integer.parseInt(m.substring(1));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        if (m.startsWith("tháng")) {
            String digits = m.replaceAll("[^0-9]", "");
            if (!digits.isBlank()) {
                try {
                    return Integer.parseInt(digits);
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
            return -1;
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
            return -1;
        }
    }

    /**
     * Thuật toán hợp nhất các khoảng thời gian làm việc bị trùng lặp hoặc liền kề (inclusive: end - start + 1).
     */
    private static int mergeAndCalculateMonths(List<int[]> intervals) {
        if (intervals.isEmpty()) return 0;

        intervals.sort(Comparator.comparingInt(a -> a[0]));

        List<int[]> merged = new ArrayList<>();
        int[] current = new int[]{intervals.get(0)[0], intervals.get(0)[1]};

        for (int i = 1; i < intervals.size(); i++) {
            int[] next = intervals.get(i);
            // Gộp cả khoảng chồng lấn lẫn khoảng liền kề (next[0] == current[1] + 1)
            if (next[0] <= current[1] + 1) {
                current[1] = Math.max(current[1], next[1]);
            } else {
                merged.add(current);
                current = new int[]{next[0], next[1]};
            }
        }
        merged.add(current);

        int totalMonths = 0;
        for (int[] inv : merged) {
            totalMonths += Math.max(1, inv[1] - inv[0] + 1);
        }
        return totalMonths;
    }
}
