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

    private static final Map<String, String> SYNONYM_MAP = new HashMap<>();
    private static final Set<String> CANONICAL_SKILLS = new LinkedHashSet<>();
    private static final Map<String, Pattern> SKILL_PATTERNS = new HashMap<>();

    // Danh sách các kỹ năng đặc biệt ngắn cần ngữ cảnh kỹ thuật
    private static final Set<String> SPECIAL_SHORT_SKILLS = Set.of("c", "r", "go");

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
        return Normalizer.normalize(text.trim().toLowerCase(), Normalizer.Form.NFC);
    }

    private static void compilePatterns() {
        for (String alias : SYNONYM_MAP.keySet()) {
            if (SPECIAL_SHORT_SKILLS.contains(alias)) {
                continue; // Xử lý regex riêng
            }

            // Với các kỹ năng chứa ký tự đặc biệt như C++, C#, .NET, UI/UX, CI/CD
            String regex;
            if (alias.equals("c++")) {
                regex = "(?i)(?:\\bc\\+\\+|\\bcpp\\b)";
            } else if (alias.equals("c#")) {
                regex = "(?i)(?:\\bc#|\\bcsharp\\b|\\bc-sharp\\b)";
            } else if (alias.equals(".net")) {
                regex = "(?i)(?:\\.net(?:\\s*core)?\\b|\\bdotnet\\b)";
            } else if (alias.equals("ui/ux")) {
                regex = "(?i)(?:\\bui\\s*\\/\\s*ux\\b|\\bui\\s*-\\s*ux\\b|\\bui\\s+ux\\b)";
            } else if (alias.equals("ci/cd")) {
                regex = "(?i)(?:\\bci\\s*\\/\\s*cd\\b|\\bci\\s*-\\s*cd\\b|\\bcicd\\b)";
            } else {
                // Ranh giới từ thông thường
                String escaped = Pattern.quote(alias);
                regex = "(?i)(?<![\\p{L}\\p{N}])" + escaped + "(?![\\p{L}\\p{N}])";
            }
            SKILL_PATTERNS.put(alias, Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS));
        }

        // Kỹ năng đặc biệt C: Phải có ngữ cảnh công nghệ/lập trình
        SKILL_PATTERNS.put("c", Pattern.compile(
                "(?i)(?:lập\\s*trình|ngôn\\s*ngữ|ngon\\s*ngu|language|programming|developer|chuyên\\s*môn|công\\s*nghệ)\\s+C\\b|\\bC\\s*\\/\\s*C\\+\\+|\\bC\\s*(?:standard|11|17|20)\\b",
                Pattern.UNICODE_CHARACTER_CLASS
        ));

        // Kỹ năng đặc biệt R: Phải có ngữ cảnh công nghệ/lập trình
        SKILL_PATTERNS.put("r", Pattern.compile(
                "(?i)(?:lập\\s*trình|ngôn\\s*ngữ|programming|language|thống\\s*kê|data|dữ\\s*liệu)\\s+R\\b|\\bR\\s+(?:language|programming|studio)\\b",
                Pattern.UNICODE_CHARACTER_CLASS
        ));

        // Kỹ năng đặc biệt Go: Phải có ngữ cảnh hoặc từ golang
        SKILL_PATTERNS.put("go", Pattern.compile(
                "(?i)(?:lập\\s*trình|ngôn\\s*ngữ|programming|language|developer)\\s+Go\\b|\\bGo\\s+language\\b|\\bgolang\\b",
                Pattern.UNICODE_CHARACTER_CLASS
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
     * Quét và trích xuất toàn bộ kỹ năng có trong văn bản CV.
     * Trả về danh sách kỹ năng chuẩn hóa (canonical), không trùng lặp.
     */
    public static List<String> extractSkills(String text) {
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }

        String normalizedText = cleanText(text);
        Set<String> matchedCanonicalSkills = new LinkedHashSet<>();

        for (Map.Entry<String, Pattern> entry : SKILL_PATTERNS.entrySet()) {
            String alias = entry.getKey();
            Pattern pattern = entry.getValue();

            Matcher matcher = pattern.matcher(normalizedText);
            if (matcher.find()) {
                String canonical = SYNONYM_MAP.get(alias);
                if (canonical != null) {
                    matchedCanonicalSkills.add(canonical);
                }
            }
        }

        return new ArrayList<>(matchedCanonicalSkills);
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
