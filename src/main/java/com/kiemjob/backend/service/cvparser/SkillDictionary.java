package com.kiemjob.backend.service.cvparser;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Từ điển kỹ năng chuyên môn đa ngành (IT, Kế toán, Kinh doanh, Marketing)
 * Hỗ trợ chuẩn hóa từ đồng nghĩa (synonyms), Unicode NFC, và xử lý an toàn
 * các kỹ năng ngắn (C, C++, C#, .NET, R, Go) bằng ngữ cảnh kỹ thuật.
 */
public class SkillDictionary {

    private static final Map<String, String> SYNONYM_MAP = new LinkedHashMap<>();
    private static final Set<String> CANONICAL_SKILLS = new LinkedHashSet<>();
    private static final Map<String, Pattern> SKILL_PATTERNS = new LinkedHashMap<>();

    // Danh sách các kỹ năng đặc biệt ngắn cần ngữ cảnh kỹ thuật hoặc danh sách kỹ năng
    private static final Set<String> SPECIAL_SHORT_SKILLS = Set.of("c", "r", "go");

    // Alias yếu (dễ trùng từ thông thường): chỉ nhận khi ở mục Kỹ năng, trong danh sách phân cách, hoặc viết hoa toàn bộ
    private static final Set<String> WEAK_ALIASES = Set.of(
            "fast", "bravo", "swift", "rust", "dart", "excel", "react", "oracle", "azure",
            "sap", "ml", "dl", "ts", "js", "kt", "go", "c", "r"
    );

    // Các alias viết hoa ngắn được chấp nhận khi viết IN HOA (VD: SAP, FAST, JS)
    private static final Set<String> UPPERCASE_ALLOWED_ALIASES = Set.of(
            "sap", "fast", "js", "ts", "ml", "dl", "kt"
    );

    // Kỹ năng mềm và ngoại ngữ: không tính vào kỹ năng chuyên môn (skillCount)
    private static final Set<String> SOFT_AND_LANGUAGE_SKILLS = Set.of(
            "tiếng anh", "tiếng nhật", "tiếng trung", "tiếng hàn",
            "làm việc nhóm", "giao tiếp", "quản lý thời gian", "giải quyết vấn đề", "tư duy phản biện",
            "thuyết trình"
    );

    private static final Pattern EMAIL_STRIP_PATTERN = Pattern.compile(
            "(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}"
    );
    private static final Pattern URL_STRIP_PATTERN = Pattern.compile(
            "(?i)(?:https?://|www\\.)\\S+"
    );
    private static final Pattern SKILLS_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:===+[ \\t]*)?(?:\\d+[\\.\\)]\\s*)?(?:kỹ\\s*năng(?:\\s*chuyên\\s*môn)?|ky\\s*nang|skills?|technical\\s*skills?|core\\s*competencies|công\\s*nghệ|technologies|programming\\s*languages?)(?:\\s*\\([^)\\n]*\\))?[ \\t]*(?:===+)?[ \\t]*:?[ \\t]*"
    );
    private static final Pattern NEXT_SECTION_HEADER = Pattern.compile(
            "(?imu)^[ \\t]*(?:===+[ \\t]*)?(?:\\d+[\\.\\)]\\s*)?(?:kinh\\s*nghiệm(?:\\s*làm\\s*việc)?|experience|học\\s*vấn|education|dự\\s*án|projects|chứng\\s*chỉ|certifications|hoạt\\s*động|activities|giải\\s*thưởng|awards|sở\\s*thích|hobbies|mục\\s*tiêu|thông\\s*tin)(?:\\s*\\([^)\\n]*\\))?[ \\t]*(?:===+)?[ \\t]*:?[ \\t]*$"
    );

    static {
        // =========================================================================
        // 1. NHÓM CÔNG NGHỆ THÔNG TIN & PHẦN MỀM (IT & SOFTWARE)
        // =========================================================================
        addSkill("java");
        addSynonym("core java", "java");
        addSynonym("java core", "java");

        addSkill("spring boot");
        addSynonym("springboot", "spring boot");
        addSynonym("spring-boot", "spring boot");
        addSynonym("spring framework", "spring boot");

        addSkill("python");
        addSkill("django");
        addSkill("flask");
        addSkill("fastapi");

        addSkill("javascript");
        addSynonym("js", "javascript");

        addSkill("typescript");
        addSynonym("ts", "typescript");

        addSkill("react");
        addSynonym("reactjs", "react");
        addSynonym("react.js", "react");
        addSynonym("react js", "react");
        addSynonym("react native", "react native");

        addSkill("vue");
        addSynonym("vuejs", "vue");
        addSynonym("vue.js", "vue");
        addSynonym("vue js", "vue");

        addSkill("angular");
        addSynonym("angularjs", "angular");
        addSynonym("angular.js", "angular");

        addSkill("node.js");
        addSynonym("nodejs", "node.js");
        addSynonym("node js", "node.js");

        addSkill("next.js");
        addSynonym("nextjs", "next.js");

        addSkill("nest.js");
        addSynonym("nestjs", "nest.js");

        addSkill("express.js");
        addSynonym("expressjs", "express.js");

        addSkill("html");
        addSynonym("html5", "html");
        addSkill("css");
        addSynonym("css3", "css");
        addSkill("tailwind css");
        addSynonym("tailwind", "tailwind css");
        addSynonym("tailwindcss", "tailwind css");
        addSkill("bootstrap");
        addSkill("redux");
        addSynonym("redux toolkit", "redux");
        addSynonym("rtk", "redux");
        addSkill("sass");
        addSynonym("scss", "sass");

        addSkill("php");
        addSkill("laravel");
        addSkill("symfony");

        addSkill("c#");
        addSynonym("csharp", "c#");
        addSynonym("c sharp", "c#");

        addSkill(".net");
        addSynonym("dotnet", ".net");
        addSynonym(".net core", ".net");
        addSynonym("asp.net", ".net");

        addSkill("c++");
        addSynonym("cpp", "c++");

        addSkill("c"); // Xử lý kỹ thuật đặc biệt

        addSkill("go");
        addSynonym("golang", "go");

        addSkill("rust");
        addSkill("ruby");
        addSkill("ruby on rails");
        addSynonym("rails", "ruby on rails");

        addSkill("swift");
        addSkill("kotlin");
        addSkill("flutter");
        addSkill("dart");

        // Database & Cache
        addSkill("sql");
        addSkill("postgresql");
        addSynonym("postgres", "postgresql");
        addSynonym("postgres sql", "postgresql");
        addSkill("mysql");
        addSkill("oracle");
        addSkill("sql server");
        addSynonym("mssql", "sql server");
        addSkill("mongodb");
        addSynonym("mongo", "mongodb");
        addSkill("redis");
        addSkill("elasticsearch");
        addSynonym("elastic search", "elasticsearch");

        // DevOps & Cloud
        addSkill("docker");
        addSkill("kubernetes");
        addSynonym("k8s", "kubernetes");
        addSkill("aws");
        addSynonym("amazon web services", "aws");
        addSkill("gcp");
        addSynonym("google cloud", "gcp");
        addSynonym("google cloud platform", "gcp");
        addSkill("azure");
        addSkill("ci/cd");
        addSynonym("cicd", "ci/cd");
        addSynonym("ci-cd", "ci/cd");
        addSkill("jenkins");
        addSkill("terraform");
        addSkill("ansible");
        addSkill("git");
        addSynonym("github", "git");
        addSynonym("gitlab", "git");
        addSkill("linux");
        addSkill("nginx");
        addSkill("kafka");
        addSkill("rabbitmq");
        addSkill("microservices");
        addSkill("rest api");
        addSynonym("restful api", "rest api");
        addSynonym("restful", "rest api");
        addSkill("graphql");

        // AI / Data
        addSkill("machine learning");
        addSynonym("ml", "machine learning");
        addSkill("deep learning");
        addSynonym("dl", "deep learning");
        addSkill("data analysis");
        addSynonym("phân tích dữ liệu", "data analysis");
        addSkill("pandas");
        addSkill("numpy");
        addSkill("tensorflow");
        addSkill("pytorch");
        addSkill("scikit-learn");
        addSynonym("sklearn", "scikit-learn");
        addSkill("r"); // Xử lý kỹ thuật đặc biệt
        addSkill("power bi");
        addSynonym("powerbi", "power bi");
        addSkill("tableau");

        // Testing & QA
        addSkill("selenium");
        addSkill("postman");
        addSkill("unit test");
        addSynonym("unit testing", "unit test");
        addSkill("manual testing");
        addSkill("automation testing");
        addSkill("jmeter");
        addSkill("jira");

        // =========================================================================
        // 2. NHÓM KẾ TOÁN & TÀI CHÍNH (ACCOUNTING & FINANCE)
        // =========================================================================
        addSkill("kế toán");
        addSynonym("ke toan", "kế toán");
        addSynonym("kt", "kế toán");

        addSkill("kế toán tổng hợp");
        addSynonym("ke toan tong hop", "kế toán tổng hợp");
        addSkill("kế toán thuế");
        addSynonym("ke toan thue", "kế toán thuế");
        addSkill("kế toán nội bộ");
        addSkill("kế toán kho");
        addSkill("kế toán công nợ");
        addSkill("kế toán thanh toán");

        addSkill("báo cáo tài chính");
        addSynonym("bctc", "báo cáo tài chính");
        addSynonym("bao cao tai chinh", "báo cáo tài chính");

        addSkill("báo cáo thuế");
        addSynonym("bao cao thue", "báo cáo thuế");
        addSynonym("kê khai thuế", "báo cáo thuế");
        addSynonym("quyết toán thuế", "báo cáo thuế");

        addSkill("misa");
        addSynonym("misa sme", "misa");
        addSynonym("phần mềm misa", "misa");
        addSkill("fast");
        addSynonym("phần mềm fast", "fast");
        addSkill("bravo");
        addSkill("sap");
        addSynonym("sap erp", "sap");

        addSkill("excel");
        addSynonym("ms excel", "excel");
        addSynonym("excel nâng cao", "excel");

        addSkill("hóa đơn điện tử");
        addSkill("quản trị tài chính");
        addSkill("kiểm toán");

        // =========================================================================
        // 3. NHÓM KINH DOANH & BÁN HÀNG (SALES & BUSINESS)
        // =========================================================================
        addSkill("b2b sales");
        addSynonym("sales b2b", "b2b sales");
        addSynonym("bán hàng b2b", "b2b sales");

        addSkill("b2c sales");
        addSynonym("sales b2c", "b2c sales");

        addSkill("chăm sóc khách hàng");
        addSynonym("cskh", "chăm sóc khách hàng");
        addSynonym("customer care", "chăm sóc khách hàng");
        addSynonym("customer service", "chăm sóc khách hàng");

        addSkill("đàm phán");
        addSynonym("kỹ năng đàm phán", "đàm phán");
        addSynonym("negotiation", "đàm phán");

        addSkill("thuyết trình");
        addSynonym("presentation", "thuyết trình");

        addSkill("telesales");
        addSynonym("telemarketing", "telesales");

        addSkill("crm");
        addSynonym("quản trị crm", "crm");
        addSkill("phát triển thị trường");
        addSynonym("business development", "phát triển thị trường");

        addSkill("quản lý đội ngũ");
        addSynonym("team management", "quản lý đội ngũ");

        // =========================================================================
        // 4. NHÓM MARKETING & TRUYỀN THÔNG (MARKETING & MEDIA)
        // =========================================================================
        addSkill("digital marketing");
        addSynonym("tiếp thị số", "digital marketing");

        addSkill("seo");
        addSynonym("tối ưu hóa tìm kiếm", "seo");

        addSkill("google ads");
        addSynonym("adwords", "google ads");
        addSynonym("google adwords", "google ads");

        addSkill("facebook ads");
        addSynonym("fb ads", "facebook ads");
        addSynonym("quảng cáo facebook", "facebook ads");

        addSkill("tiktok ads");

        addSkill("content marketing");
        addSynonym("sáng tạo nội dung", "content marketing");
        addSynonym("content creator", "content marketing");
        addSynonym("copywriting", "content marketing");

        addSkill("email marketing");
        addSkill("google analytics");
        addSynonym("ga4", "google analytics");

        // Design & UI/UX
        addSkill("ui/ux");
        addSynonym("ui ux", "ui/ux");
        addSynonym("ui-ux", "ui/ux");
        addSkill("figma");
        addSkill("photoshop");
        addSynonym("adobe photoshop", "photoshop");
        addSkill("illustrator");
        addSynonym("adobe illustrator", "illustrator");
        addSkill("canva");

        // =========================================================================
        // 5. NGOẠI NGỮ & KỸ NĂNG MỀM (LANGUAGES & SOFT SKILLS)
        // =========================================================================
        addSkill("tiếng anh");
        addSynonym("english", "tiếng anh");
        addSynonym("toeic", "tiếng anh");
        addSynonym("ielts", "tiếng anh");

        addSkill("tiếng nhật");
        addSynonym("japanese", "tiếng nhật");
        addSynonym("jlpt", "tiếng nhật");

        addSkill("tiếng trung");
        addSynonym("chinese", "tiếng trung");
        addSynonym("hsk", "tiếng trung");

        addSkill("tiếng hàn");
        addSynonym("korean", "tiếng hàn");
        addSynonym("topik", "tiếng hàn");

        addSkill("làm việc nhóm");
        addSynonym("teamwork", "làm việc nhóm");
        addSkill("giao tiếp");
        addSynonym("communication", "giao tiếp");
        addSynonym("kỹ năng giao tiếp", "giao tiếp");
        addSkill("quản lý thời gian");
        addSynonym("time management", "quản lý thời gian");
        addSkill("giải quyết vấn đề");
        addSynonym("problem solving", "giải quyết vấn đề");
        addSkill("tư duy phản biện");
        addSynonym("critical thinking", "tư duy phản biện");

        // Tiền biên dịch (Pre-compile) regex cho từng kỹ năng
        compilePatterns();
    }

    private static void addSkill(String canonicalSkill) {
        String normalized = cleanText(canonicalSkill);
        CANONICAL_SKILLS.add(normalized);
        SYNONYM_MAP.put(normalized, normalized);
    }

    private static void addSynonym(String alias, String canonicalSkill) {
        String normAlias = cleanText(alias);
        String normCanonical = cleanText(canonicalSkill);
        CANONICAL_SKILLS.add(normCanonical);
        SYNONYM_MAP.put(normAlias, normCanonical);
    }

    private static String cleanText(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
    }

    private static String normalizeKeepCase(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    private static void compilePatterns() {
        for (String alias : SYNONYM_MAP.keySet()) {
            if (SPECIAL_SHORT_SKILLS.contains(alias)) {
                continue; // Xử lý regex riêng
            }

            // Với các kỹ năng chứa ký tự đặc biệt như C++, C#, .NET, UI/UX, CI/CD
            String regex;
            if (alias.equals("c++")) {
                regex = "(?i)(?:(?<![\\p{L}\\p{N}])c\\+\\+(?![\\p{L}\\p{N}])|\\bc\\+\\+|\\bcpp\\b)";
            } else if (alias.equals("c#")) {
                regex = "(?i)(?:\\bc#|\\bcsharp\\b|\\bc-sharp\\b)";
            } else if (alias.equals(".net")) {
                // Loại trừ tên miền/email (vd: abc.net, a@abc.net)
                regex = "(?i)(?<![\\p{L}\\p{N}@_-])\\.net(?:\\s*core)?\\b|\\bdotnet\\b";
            } else if (alias.equals("ui/ux")) {
                regex = "(?i)(?:\\bui\\s*\\/\\s*ux\\b|\\bui\\s*-\\s*ux\\b|\\bui\\s+ux\\b)";
            } else if (alias.equals("ci/cd")) {
                regex = "(?i)(?:\\bci\\s*\\/\\s*cd\\b|\\bci\\s*-\\s*cd\\b|\\bcicd\\b)";
            } else {
                String escaped = Pattern.quote(alias);
                regex = "(?i)(?<![\\p{L}\\p{N}])" + escaped + "(?![\\p{L}\\p{N}])";
            }
            SKILL_PATTERNS.put(alias, Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS));
        }

        // Kỹ năng đặc biệt C: ngữ cảnh kỹ thuật hoặc nằm trong danh sách kỹ năng (VD: "Java, C, Python")
        SKILL_PATTERNS.put("c", Pattern.compile(
                "(?iu)(?<![\\p{L}\\p{N}])c(?![\\p{L}\\p{N}+#])"
        ));

        // Kỹ năng đặc biệt R
        SKILL_PATTERNS.put("r", Pattern.compile(
                "(?iu)(?<![\\p{L}\\p{N}])r(?![\\p{L}\\p{N}])"
        ));

        // Kỹ năng đặc biệt Go
        SKILL_PATTERNS.put("go", Pattern.compile(
                "(?iu)(?<![\\p{L}\\p{N}])go(?![\\p{L}\\p{N}])"
        ));
    }

    /**
     * Chuẩn hóa một kỹ năng đơn lẻ từ người dùng hoặc từ khóa tìm kiếm.
     * Áp dụng Unicode NFC, lowercase, và tra cứu từ điển đồng nghĩa.
     */
    public static String normalizeSkill(String skill) {
        if (skill == null || skill.isBlank()) {
            return null;
        }
        String cleaned = cleanText(skill);
        return SYNONYM_MAP.getOrDefault(cleaned, cleaned);
    }

    /**
     * Chuẩn hóa danh sách kỹ năng người dùng chọn, loại bỏ trùng lặp và rỗng.
     */
    public static List<String> normalizeSkills(List<String> skills) {
        if (skills == null || skills.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String s : skills) {
            String norm = normalizeSkill(s);
            if (norm != null && !norm.isBlank()) {
                result.add(norm);
            }
        }
        return new ArrayList<>(result);
    }

    /**
     * Quét và trích xuất kỹ năng chuyên môn có trong văn bản CV.
     * Trả về danh sách kỹ năng chuẩn hóa (canonical), không trùng lặp, giữ ổn định theo thứ tự xuất hiện.
     */
    public static List<String> extractSkills(String text) {
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }

        // Loại bỏ email và URL trước khi quét để tránh khớp tên miền (.net)
        String sanitized = normalizeKeepCase(text);
        sanitized = EMAIL_STRIP_PATTERN.matcher(sanitized).replaceAll(" ");
        sanitized = URL_STRIP_PATTERN.matcher(sanitized).replaceAll(" ");
        String lowerText = sanitized.toLowerCase(Locale.ROOT);

        int[] skillSectionBounds = findSkillsSectionBounds(sanitized);
        Map<String, Integer> matchedWithFirstPos = new LinkedHashMap<>();

        for (Map.Entry<String, Pattern> entry : SKILL_PATTERNS.entrySet()) {
            String alias = entry.getKey();
            String canonical = SYNONYM_MAP.get(alias);
            if (canonical == null || SOFT_AND_LANGUAGE_SKILLS.contains(canonical)) {
                continue;
            }

            Pattern pattern = entry.getValue();
            Matcher matcher = pattern.matcher(lowerText);
            boolean isWeak = WEAK_ALIASES.contains(alias);

            while (matcher.find()) {
                int start = matcher.start();
                int end = matcher.end();

                if (isWeak && !isValidWeakAliasMatch(alias, sanitized, lowerText, start, end, skillSectionBounds)) {
                    continue;
                }

                matchedWithFirstPos.merge(canonical, start, Math::min);
                break;
            }
        }

        // Loại mục cha khi đã có mục con (ví dụ: có "kế toán tổng hợp" thì bỏ "kế toán")
        removeParentIfChildPresent(matchedWithFirstPos);

        return matchedWithFirstPos.entrySet().stream()
                .sorted(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .toList();
    }

    private static int[] findSkillsSectionBounds(String text) {
        Matcher startMatcher = SKILLS_SECTION_HEADER.matcher(text);
        if (!startMatcher.find()) {
            return null;
        }
        int start = startMatcher.start();
        String sub = text.substring(startMatcher.end());
        Matcher endMatcher = NEXT_SECTION_HEADER.matcher(sub);
        int end = endMatcher.find()
                ? startMatcher.end() + endMatcher.start()
                : Math.min(text.length(), startMatcher.end() + 1500);
        return new int[]{start, end};
    }

    private static boolean isValidWeakAliasMatch(
            String alias,
            String originalText,
            String lowerText,
            int start,
            int end,
            int[] skillSectionBounds
    ) {
        // Loại bỏ trường hợp đứng ngay sau số (vd: "500 ml")
        if ("ml".equals(alias)) {
            int i = start - 1;
            while (i >= 0 && originalText.charAt(i) == ' ') i--;
            if (i >= 0 && Character.isDigit(originalText.charAt(i))) {
                return false;
            }
        }

        // Với các kỹ năng siêu ngắn (c, r, go): cần ngữ cảnh kỹ thuật hoặc nằm trong danh sách kỹ năng (có dấu phân cách / nhãn)
        if (SPECIAL_SHORT_SKILLS.contains(alias)) {
            if (hasSpecialTechContext(alias, lowerText, start, end)) {
                return true;
            }
            return isListToken(originalText, start, end, true);
        }

        // (a) Nằm trong mục Kỹ năng / Skills
        if (skillSectionBounds != null && start >= skillSectionBounds[0] && end <= skillSectionBounds[1]) {
            return true;
        }

        // (b) Là token độc lập trong danh sách phân cách bằng , ; | • / - hoặc dòng bullet
        if (isListToken(originalText, start, end, false)) {
            return true;
        }

        // (c) Khớp đúng kiểu chữ IN HOA (VD: SAP, FAST, JS, TS, ML, DL, KT)
        if (UPPERCASE_ALLOWED_ALIASES.contains(alias)) {
            String matchedRaw = originalText.substring(start, end);
            return matchedRaw.equals(matchedRaw.toUpperCase(Locale.ROOT))
                    && matchedRaw.chars().anyMatch(Character::isLetter);
        }

        return false;
    }

    private static boolean hasSpecialTechContext(String alias, String lowerText, int start, int end) {
        int winStart = Math.max(0, start - 35);
        int winEnd = Math.min(lowerText.length(), end + 30);
        String before = lowerText.substring(winStart, start);
        String after = lowerText.substring(end, winEnd);

        if ("c".equals(alias)) {
            return before.matches("(?is).*(?:lập\\s*trình|ngôn\\s*ngữ|ngon\\s*ngu|language|programming|developer|chuyên\\s*môn|công\\s*nghệ)\\s*$")
                    || after.matches("(?is)^\\s*(?:/\\s*c\\+\\+|standard|11|17|20)\\b.*");
        }
        if ("r".equals(alias)) {
            return before.matches("(?is).*(?:lập\\s*trình|ngôn\\s*ngữ|programming|language|thống\\s*kê|data|dữ\\s*liệu)\\s*$")
                    || after.matches("(?is)^\\s+(?:language|programming|studio)\\b.*");
        }
        if ("go".equals(alias)) {
            return before.matches("(?is).*(?:lập\\s*trình|ngôn\\s*ngữ|programming|language|developer)\\s*$")
                    || after.matches("(?is)^\\s+language\\b.*");
        }
        return false;
    }

    private static boolean isListToken(String text, int start, int end, boolean requireMultiItemOrColon) {
        int lineStart = text.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
        int lineEnd = text.indexOf('\n', end);
        if (lineEnd < 0) lineEnd = text.length();

        String line = text.substring(lineStart, lineEnd);
        int relStart = start - lineStart;
        int relEnd = end - lineStart;

        int i = relStart - 1;
        while (i >= 0 && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) i--;
        boolean validLeft = (i < 0) || ",;:|•/-*".indexOf(line.charAt(i)) >= 0;

        int j = relEnd;
        while (j < line.length() && (line.charAt(j) == ' ' || line.charAt(j) == '\t')) j++;
        boolean validRight = (j >= line.length()) || ",;|•/.)".indexOf(line.charAt(j)) >= 0;

        if (!validLeft || !validRight) {
            return false;
        }
        if (!requireMultiItemOrColon) {
            return true;
        }
        // Với C/R/Go không có từ khóa ngữ cảnh, yêu cầu dòng phải dạng danh sách (có ',', ';', '|', '/', hoặc ':')
        return line.contains(",") || line.contains(";") || line.contains("|") || line.contains("/") || line.contains(":");
    }

    private static void removeParentIfChildPresent(Map<String, Integer> matched) {
        if (matched.containsKey("kế toán")) {
            boolean hasChild = matched.keySet().stream()
                    .anyMatch(k -> !k.equals("kế toán") && k.startsWith("kế toán "));
            if (hasChild) {
                matched.remove("kế toán");
            }
        }
    }

    /**
     * Trả về toàn bộ danh mục kỹ năng chuẩn để hỗ trợ gợi ý (autocomplete).
     */
    public static Set<String> getAllKnownSkills() {
        return Collections.unmodifiableSet(CANONICAL_SKILLS);
    }

    /**
     * Tìm kiếm gợi ý kỹ năng theo tiền tố / từ khóa (autocomplete cho Nhà tuyển dụng).
     */
    public static List<String> searchSkills(String query, int limit) {
        int maxResults = limit > 0 ? limit : 10;
        if (query == null || query.isBlank()) {
            return CANONICAL_SKILLS.stream().limit(maxResults).toList();
        }
        String cleaned = cleanText(query);
        return CANONICAL_SKILLS.stream()
                .filter(s -> s.contains(cleaned))
                .limit(maxResults)
                .toList();
    }
}
