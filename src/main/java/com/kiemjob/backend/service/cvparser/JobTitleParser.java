package com.kiemjob.backend.service.cvparser;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nhận diện chức danh công việc và cấp bậc (Seniority) từ CV:
 * - Tránh bắt nhầm từ khóa (ví dụ "chính sách" không được nhận là cấp bậc "chính").
 * - Hỗ trợ nhóm chức danh tương đương để tính điểm phù hợp linh hoạt (1.0 / 0.7 / 0.4 / 0.0).
 */
public class JobTitleParser {

    // Danh sách chức danh phổ biến (đầy đủ cả các chức danh trong EQUIVALENT_GROUPS)
    private static final List<String> COMMON_TITLES = List.of(
            "backend developer", "java developer", "python developer", "nodejs developer", "golang developer",
            "backend engineer", "lập trình viên backend",
            "frontend developer", "react developer", "vue developer", "angular developer",
            "frontend engineer", "lập trình viên frontend",
            "fullstack developer", "full stack developer", "fullstack engineer", "lập trình viên fullstack",
            "software engineer",
            "mobile developer", "ios developer", "android developer", "flutter developer",
            "devops engineer", "cloud engineer", "system engineer", "data engineer",
            "data analyst", "data scientist", "ai engineer", "machine learning engineer",
            "qa engineer", "qc engineer", "tester", "automation tester",
            "ui/ux designer", "ui designer", "ux designer", "graphic designer",
            "product owner", "product manager", "scrum master", "project manager",
            "kế toán tổng hợp", "kế toán thuế", "kế toán nội bộ", "kế toán kho", "kế toán thanh toán",
            "kế toán viên", "chuyên viên kế toán",
            "chuyên viên kinh doanh", "nhân viên kinh doanh", "b2b sales executive", "sales executive",
            "chuyên viên marketing", "digital marketing executive", "marketing specialist", "nhân viên marketing",
            "content creator", "seo specialist"
    );

    private static final Map<String, Pattern> COMMON_TITLE_PATTERNS = new LinkedHashMap<>();

    static {
        for (String title : COMMON_TITLES) {
            String regex = "(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(title) + "(?![\\p{L}\\p{N}])";
            COMMON_TITLE_PATTERNS.put(title, Pattern.compile(regex));
        }
    }

    private static final Set<String> TITLE_STOP_WORDS = Set.of(
            "senior", "junior", "fresher", "intern", "middle", "lead", "leader", "manager",
            "nhân", "viên", "chuyên", "của", "và", "cho", "tại", "the", "for", "with", "and"
    );

    // Nhóm chức danh tương đương
    private static final List<Set<String>> EQUIVALENT_GROUPS = List.of(
            Set.of("backend developer", "java developer", "python developer", "nodejs developer", "golang developer", "backend engineer", "lập trình viên backend"),
            Set.of("frontend developer", "react developer", "vue developer", "angular developer", "frontend engineer", "lập trình viên frontend"),
            Set.of("fullstack developer", "full stack developer", "fullstack engineer", "lập trình viên fullstack"),
            Set.of("devops engineer", "cloud engineer", "site reliability engineer", "sre", "system administrator"),
            Set.of("data analyst", "data specialist", "business intelligence analyst", "bi analyst"),
            Set.of("kế toán tổng hợp", "kế toán thuế", "kế toán nội bộ", "kế toán viên", "chuyên viên kế toán"),
            Set.of("nhân viên kinh doanh", "chuyên viên kinh doanh", "b2b sales executive", "sales b2b", "sales executive"),
            Set.of("chuyên viên marketing", "digital marketing executive", "marketing specialist", "nhân viên marketing")
    );

    // Regex cấp bậc (Seniority) với ranh giới từ
    private static final Pattern INTERN_PATTERN = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:thực\\s*tập(?:\\s*sinh)?|intern(?:ship)?|trainee)(?![\\p{L}\\p{N}])");
    private static final Pattern FRESHER_PATTERN = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:fresher|mới\\s*tốt\\s*nghiệp|entry\\s*level)(?![\\p{L}\\p{N}])");
    private static final Pattern JUNIOR_PATTERN = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:junior|jr\\.?)(?![\\p{L}\\p{N}])");
    private static final Pattern SENIOR_PATTERN = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:senior|sr\\.?|chuyên\\s*viên\\s*chính|kỹ\\s*sư\\s*chính|kế\\s*toán\\s*chính)(?![\\p{L}\\p{N}])");
    private static final Pattern LEAD_PATTERN = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:team\\s*lead|tech\\s*lead|trưởng\\s*nhóm|leader)(?![\\p{L}\\p{N}])");
    private static final Pattern MANAGER_TITLE_PATTERN = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:trưởng\\s*phòng|quản\\s*lý|manager|director|giám\\s*đốc|head\\s*of)(?![\\p{L}\\p{N}])");
    private static final Pattern NON_MANAGER_SKILL_PHRASE = Pattern.compile("(?iu)(?:kỹ\\s*năng\\s+quản\\s*lý|quản\\s*lý\\s+thời\\s*gian)");
    private static final Pattern POSITION_LABEL_LINE = Pattern.compile("(?iu)(?:vị\\s*trí|position|chức\\s*danh|role|title)\\s*[:\\-|]");

    public static List<String> extractJobTitles(String fullText) {
        if (fullText == null || fullText.isBlank()) {
            return Collections.emptyList();
        }

        String lower = java.text.Normalizer.normalize(fullText, java.text.Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT);
        Set<String> titlesFound = new LinkedHashSet<>();

        for (Map.Entry<String, Pattern> entry : COMMON_TITLE_PATTERNS.entrySet()) {
            if (entry.getValue().matcher(lower).find()) {
                titlesFound.add(entry.getKey());
            }
        }

        return new ArrayList<>(titlesFound);
    }

    public static String parseSeniority(String text, Double yearsExperience) {
        return parseSeniority(text, yearsExperience, yearsExperience != null && yearsExperience > 0.0);
    }

    public static String parseSeniorityFromExperience(String text, ExperienceParser.ExperienceResult expResult) {
        Double years = expResult != null ? expResult.yearsExperience() : null;
        boolean found = expResult != null && expResult.found();
        return parseSeniority(text, years, found);
    }

    public static String parseSeniority(String text, Double yearsExperience, boolean experienceFound) {
        if (text == null) text = "";

        String keywordSeniority = detectKeywordSeniority(text);

        // Nếu số năm kinh nghiệm < 1 mà từ khóa ra senior/lead/manager -> mâu thuẫn dữ liệu -> hạ về unknown
        if (yearsExperience != null && yearsExperience < 1.0
                && ("manager".equals(keywordSeniority) || "lead".equals(keywordSeniority) || "senior".equals(keywordSeniority))) {
            return "unknown";
        }

        if (keywordSeniority != null) {
            return keywordSeniority;
        }

        // Suy luận dựa trên số năm kinh nghiệm khi thực sự tìm được khoảng thời gian/kinh nghiệm
        if (experienceFound && yearsExperience != null) {
            if (yearsExperience >= 5.0) return "senior";
            if (yearsExperience >= 2.0) return "middle";
            if (yearsExperience >= 1.0) return "junior";
            if (yearsExperience > 0.0) return "fresher";
            return "intern";
        }

        return "unknown";
    }

    private static String detectKeywordSeniority(String text) {
        if (hasManagerInTitleOrPosition(text)) return "manager";
        if (LEAD_PATTERN.matcher(text).find()) return "lead";
        if (SENIOR_PATTERN.matcher(text).find()) return "senior";
        if (JUNIOR_PATTERN.matcher(text).find()) return "junior";
        if (FRESHER_PATTERN.matcher(text).find()) return "fresher";
        if (INTERN_PATTERN.matcher(text).find()) return "intern";
        return null;
    }

    private static boolean hasManagerInTitleOrPosition(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String[] lines = text.replace("\r\n", "\n").replace("\r", "\n").split("\n");
        int nonEmptyCount = 0;
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            nonEmptyCount++;
            // Chỉ xét các dòng headline đầu CV (5 dòng đầu không rỗng) hoặc dòng chứa nhãn Vị trí/Position/Chức danh
            boolean isHeaderLine = nonEmptyCount <= 5;
            boolean isPositionLine = POSITION_LABEL_LINE.matcher(line).find();
            if (isHeaderLine || isPositionLine) {
                String cleanedLine = NON_MANAGER_SKILL_PHRASE.matcher(line).replaceAll(" ");
                if (MANAGER_TITLE_PATTERN.matcher(cleanedLine).find()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * So khớp mức độ tương thích giữa chức danh yêu cầu và chức danh của CV:
     * - 1.0: Khớp chính xác
     * - 0.7: Nằm trong cùng nhóm tương đương (VD: Java Developer ~ Backend Developer)
     * - 0.4: Có từ khóa chung (VD: cùng chứa 'developer' hoặc 'kế toán')
     * - 0.0: Không khớp
     */
    public static double calculateTitleMatchScore(String requestedTitle, List<String> cvTitles, String cvHeadline) {
        if (requestedTitle == null || requestedTitle.isBlank()) {
            return 1.0;
        }

        String reqNorm = java.text.Normalizer.normalize(requestedTitle.trim(), java.text.Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT);
        List<String> allCvTitles = new ArrayList<>();
        if (cvTitles != null) {
            for (String t : cvTitles) {
                if (t != null && !t.isBlank() && t.trim().length() >= 3) {
                    allCvTitles.add(java.text.Normalizer.normalize(t.trim(), java.text.Normalizer.Form.NFC)
                            .toLowerCase(Locale.ROOT));
                }
            }
        }
        if (cvHeadline != null && !cvHeadline.isBlank() && cvHeadline.trim().length() >= 3) {
            allCvTitles.add(java.text.Normalizer.normalize(cvHeadline.trim(), java.text.Normalizer.Form.NFC)
                    .toLowerCase(Locale.ROOT));
        }

        if (allCvTitles.isEmpty()) {
            return 0.0;
        }

        double maxScore = 0.0;
        for (String normCv : allCvTitles) {
            if (normCv.contains(reqNorm) || reqNorm.contains(normCv)) {
                return 1.0;
            }

            // Kiểm tra nhóm tương đương
            for (Set<String> group : EQUIVALENT_GROUPS) {
                boolean reqInGroup = group.stream().anyMatch(t -> reqNorm.contains(t) || t.contains(reqNorm));
                boolean cvInGroup = group.stream().anyMatch(t -> normCv.contains(t) || t.contains(normCv));
                if (reqInGroup && cvInGroup) {
                    maxScore = Math.max(maxScore, 0.7);
                }
            }

            // Kiểm tra từ khóa chung cơ bản (loại bỏ stop-word và từ cấp bậc)
            String[] reqWords = reqNorm.split("\\s+");
            for (String rw : reqWords) {
                if (rw.length() >= 3 && !TITLE_STOP_WORDS.contains(rw) && normCv.contains(rw)) {
                    maxScore = Math.max(maxScore, 0.4);
                }
            }
        }

        return maxScore;
    }
}
