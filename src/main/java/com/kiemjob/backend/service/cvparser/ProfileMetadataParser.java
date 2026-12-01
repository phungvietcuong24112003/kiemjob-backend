package com.kiemjob.backend.service.cvparser;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bóc tách địa điểm từ phần thông tin liên hệ và nhận diện ngành nghề chính từ chức danh/kỹ năng/toàn văn.
 */
public class ProfileMetadataParser {

    private static final Pattern DIACRITICS_PATTERN = Pattern.compile("\\p{M}+");

    private static final Pattern ADDRESS_LABEL_LINE = Pattern.compile(
            "(?iu)^[ \\t]*(?:địa\\s*chỉ|dia\\s*chi|address|nơi\\s*ở|noi\\s*o|chỗ\\s*ở|khu\\s*vực|location)\\s*[:\\-]\\s*(.+)$"
    );

    private static final Pattern ORG_PREFIX_BEFORE_PROVINCE = Pattern.compile(
            "(?iu)(?:đại\\s*học|dai\\s*hoc|học\\s*viện|hoc\\s*vien|trường|truong|công\\s*ty|cong\\s*ty|tập\\s*đoàn|tap\\s*doan|university|college|institute|bệnh\\s*viện|benh\\s*vien)[^\\n,]{0,40}$"
    );

    private static final Pattern LIKELY_NAME_LINE = Pattern.compile(
            "^[\\p{L}]+(?:\\s+[\\p{L}]+){1,4}$"
    );

    private static final List<String> PROVINCES = List.of(
            "Hà Nội", "Hồ Chí Minh", "Đà Nẵng", "Hải Phòng", "Cần Thơ",
            "Bình Dương", "Đồng Nai", "Bà Rịa - Vũng Tàu", "Bắc Ninh", "Hải Dương",
            "Hưng Yên", "Quảng Ninh", "Thái Nguyên", "Vĩnh Phúc", "Nam Định",
            "Thái Bình", "Ninh Bình", "Hà Nam", "Phú Thọ", "Bắc Giang",
            "Thanh Hóa", "Nghệ An", "Hà Tĩnh", "Quảng Bình", "Quảng Trị",
            "Thừa Thiên Huế", "Quảng Nam", "Quảng Ngãi", "Bình Định", "Phú Yên",
            "Khánh Hòa", "Ninh Thuận", "Bình Thuận", "Kon Tum", "Gia Lai",
            "Đắk Lắk", "Đắk Nông", "Lâm Đồng", "Bình Phước", "Tây Ninh",
            "Long An", "Tiền Giang", "Bến Tre", "Trà Vinh", "Vĩnh Long",
            "Đồng Tháp", "An Giang", "Kiên Giang", "Hậu Giang", "Sóc Trăng",
            "Bạc Liêu", "Cà Mau", "Lào Cai", "Yên Bái", "Điện Biên",
            "Hòa Bình", "Lai Châu", "Sơn La", "Hà Giang", "Cao Bằng",
            "Bắc Kạn", "Lạng Sơn", "Tuyên Quang"
    );

    private record ProvinceMatcherEntry(String canonicalProvince, Pattern accentedPattern, Pattern unaccentedPattern) {}

    private static final List<ProvinceMatcherEntry> PROVINCE_MATCHERS = buildProvinceMatchers();

    private static List<ProvinceMatcherEntry> buildProvinceMatchers() {
        List<ProvinceMatcherEntry> list = new ArrayList<>();
        for (String province : PROVINCES) {
            String accentedRegex = buildProvinceRegex(province, true);
            String unaccentedRegex = buildProvinceRegex(stripAccents(province), false);
            list.add(new ProvinceMatcherEntry(
                    province,
                    Pattern.compile(accentedRegex, Pattern.UNICODE_CHARACTER_CLASS),
                    Pattern.compile(unaccentedRegex, Pattern.UNICODE_CHARACTER_CLASS)
            ));
        }
        return Collections.unmodifiableList(list);
    }

    private static String buildProvinceRegex(String baseName, boolean accented) {
        String escaped = Pattern.quote(baseName.toLowerCase(Locale.ROOT));
        StringBuilder sb = new StringBuilder("(?i)(?<![\\p{L}\\p{N}])(?:").append(escaped);
        if ("Hà Nội".equals(baseName) || "ha noi".equals(baseName)) {
            sb.append("|tp\\.?\\s*hà\\s*nội|tp\\.?\\s*ha\\s*noi|ha\\s*noi");
            if (!accented) {
                sb.append("|hn");
            }
        } else if ("Hồ Chí Minh".equals(baseName) || "ho chi minh".equals(baseName)) {
            sb.append("|tp\\.?\\s*hcm|tphcm|hcm|sài\\s*gòn|sai\\s*gon|ho\\s*chi\\s*minh");
        } else if ("Bà Rịa - Vũng Tàu".equals(baseName) || "ba ria - vung tau".equals(baseName)) {
            sb.append("|bà\\s*rịa\\s*vũng\\s*tàu|ba\\s*ria\\s*vung\\s*tau|brvt");
        }
        sb.append(")(?![\\p{L}\\p{N}])");
        return sb.toString();
    }

    public static final List<String> SUPPORTED_INDUSTRIES = List.of(
            "Công nghệ thông tin",
            "Marketing",
            "Kinh doanh - Bán hàng",
            "Tài chính - Kế toán",
            "Nhân sự",
            "Hành chính - Văn phòng",
            "Thiết kế - Đồ họa",
            "Giáo dục - Đào tạo",
            "Logistics - Xuất nhập khẩu",
            "Xây dựng",
            "Y tế - Dược",
            "Du lịch - Nhà hàng - Khách sạn",
            "Sản xuất - Vận hành",
            "Luật - Pháp lý"
    );

    private static final Map<String, List<String>> INDUSTRY_KEYWORDS = Map.ofEntries(
            Map.entry("Công nghệ thông tin", List.of(
                    "developer", "software engineer", "backend", "frontend", "fullstack", "programmer",
                    "lập trình", "kỹ sư phần mềm", "công nghệ thông tin", "cntt", "tester", "qa", "qc",
                    "devops", "data engineer", "ai engineer", "dba", "sysadmin", "database administrator",
                    "system administrator", "java", "python", "javascript", "typescript", "react", "vue",
                    "angular", "node.js", "express", "spring boot", "php", "laravel", "c#", ".net",
                    "html", "css", "mysql", "postgresql", "mongodb", "redis", "docker", "kubernetes",
                    "aws", "flutter", "kotlin", "swift", "rest api", "sql"
            )),
            Map.entry("Marketing", List.of(
                    "marketing", "digital marketing", "seo", "sem", "google ads", "facebook ads",
                    "tiktok ads", "content", "copywriter", "truyền thông", "pr", "brand", "marcom",
                    "google analytics", "hubspot", "social media", "performance marketing"
            )),
            Map.entry("Kinh doanh - Bán hàng", List.of(
                    "sales", "b2b", "b2c", "kinh doanh", "bán hàng", "tư vấn khách hàng",
                    "chăm sóc khách hàng", "telesales", "đàm phán", "doanh số", "account executive",
                    "business development", "crm", "chốt đơn"
            )),
            Map.entry("Tài chính - Kế toán", List.of(
                    "kế toán", "kiểm toán", "tài chính", "báo cáo tài chính", "thuế", "misa", "fast",
                    "bravo", "accountant", "auditor", "financial analyst", "công nợ", "ngân sách"
            )),
            Map.entry("Nhân sự", List.of(
                    "nhân sự", "tuyển dụng", "c&b", "hrm", "hr", "human resources", "recruiter",
                    "talent acquisition", "bhxh", "chấm công", "tính lương", "luật lao động"
            )),
            Map.entry("Hành chính - Văn phòng", List.of(
                    "hành chính", "văn phòng", "lễ tân", "thư ký", "trợ lý", "văn thư", "lưu trữ",
                    "soạn thảo văn bản", "receptionist", "office manager", "executive assistant"
            )),
            Map.entry("Thiết kế - Đồ họa", List.of(
                    "graphic designer", "thiết kế", "đồ họa", "ui/ux", "photoshop", "illustrator",
                    "figma", "indesign", "after effects", "premiere", "canva", "branding", "2d", "3d"
            )),
            Map.entry("Giáo dục - Đào tạo", List.of(
                    "giáo viên", "giảng viên", "giảng dạy", "đào tạo", "gia sư", "trợ giảng",
                    "soạn giáo án", "sư phạm", "teacher", "lecturer", "trainer", "ielts", "toeic"
            )),
            Map.entry("Logistics - Xuất nhập khẩu", List.of(
                    "logistics", "xuất nhập khẩu", "supply chain", "chuỗi cung ứng", "hải quan",
                    "khai báo hải quan", "incoterms", "vận đơn", "kho vận", "thu mua", "merchandiser"
            )),
            Map.entry("Xây dựng", List.of(
                    "xây dựng", "kiến trúc", "giám sát thi công", "dự toán", "bóc tách khối lượng",
                    "autocad", "revit", "etabs", "civil engineer", "architect", "công trình"
            )),
            Map.entry("Y tế - Dược", List.of(
                    "bác sĩ", "dược sĩ", "điều dưỡng", "y tá", "trình dược", "y tế", "dược",
                    "bệnh viện", "phòng khám", "nhà thuốc", "pharmacist", "nurse", "doctor"
            )),
            Map.entry("Du lịch - Nhà hàng - Khách sạn", List.of(
                    "du lịch", "nhà hàng", "khách sạn", "f&b", "barista", "bartender", "đầu bếp",
                    "lễ tân khách sạn", "hướng dẫn viên", "tour", "hospitality", "housekeeping"
            )),
            Map.entry("Sản xuất - Vận hành", List.of(
                    "sản xuất", "vận hành", "nhà máy", "phân xưởng", "cơ khí", "bảo trì",
                    "iso 9001", "kaizen", "lean", "5s", "hse", "plc", "cnc", "solidworks"
            )),
            Map.entry("Luật - Pháp lý", List.of(
                    "luật sư", "pháp chế", "pháp lý", "luật", "hợp đồng", "tuân thủ",
                    "tranh tụng", "sở hữu trí tuệ", "lawyer", "legal", "compliance"
            ))
    );

    private static final Map<String, Map<String, Pattern>> INDUSTRY_KEYWORD_PATTERNS = buildIndustryKeywordPatterns();

    private static Map<String, Map<String, Pattern>> buildIndustryKeywordPatterns() {
        Map<String, Map<String, Pattern>> map = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : INDUSTRY_KEYWORDS.entrySet()) {
            Map<String, Pattern> kwMap = new LinkedHashMap<>();
            for (String kw : entry.getValue()) {
                String regex = "(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(kw) + "(?![\\p{L}\\p{N}])";
                kwMap.put(kw, Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS));
            }
            map.put(entry.getKey(), Collections.unmodifiableMap(kwMap));
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * Quét địa điểm trong khối thông tin liên hệ (1000 ký tự đầu):
     * - Ưu tiên dòng có nhãn Địa chỉ / Address / Nơi ở
     * - Bỏ qua dòng đầu tiên nếu là họ tên ứng viên ("Nguyễn Long An")
     * - Chọn tỉnh xuất hiện SỚM NHẤT theo vị trí xuất hiện
     * - Bỏ qua tên tỉnh gắn sau tên trường/công ty nếu không phải dòng địa chỉ
     */
    public static String extractLocation(String fullText) {
        if (fullText == null || fullText.isBlank()) {
            return null;
        }

        String normalized = Normalizer.normalize(fullText, Normalizer.Form.NFC)
                .replace("\r\n", "\n")
                .replace("\r", "\n");
        String headerBlock = normalized.substring(0, Math.min(1000, normalized.length()));

        // 1. Ưu tiên quét các dòng có nhãn địa chỉ rõ ràng
        String[] lines = headerBlock.split("\n");
        for (String line : lines) {
            Matcher labelMatcher = ADDRESS_LABEL_LINE.matcher(line);
            if (labelMatcher.find()) {
                String fromLabeledLine = findEarliestProvince(labelMatcher.group(1), false);
                if (fromLabeledLine != null) {
                    return fromLabeledLine;
                }
            }
        }

        // 2. Quét phần header còn lại, bỏ qua dòng đầu tiên nếu là dòng họ tên thuần túy
        StringBuilder searchSpace = new StringBuilder();
        boolean firstNonEmptyChecked = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (!firstNonEmptyChecked && !trimmed.isEmpty()) {
                firstNonEmptyChecked = true;
                if (LIKELY_NAME_LINE.matcher(trimmed).matches()) {
                    continue;
                }
            }
            searchSpace.append(line).append('\n');
        }

        return findEarliestProvince(searchSpace.toString(), true);
    }

    private static String findEarliestProvince(String text, boolean ignoreOrgContext) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        String unaccented = stripAccents(lower);

        String bestProvince = null;
        int bestPos = Integer.MAX_VALUE;

        for (ProvinceMatcherEntry entry : PROVINCE_MATCHERS) {
            Matcher m = entry.accentedPattern().matcher(lower);
            while (m.find()) {
                if (ignoreOrgContext && isInsideOrganizationName(lower, m.start())) {
                    continue;
                }
                if (m.start() < bestPos) {
                    bestPos = m.start();
                    bestProvince = entry.canonicalProvince();
                }
                break;
            }

            Matcher um = entry.unaccentedPattern().matcher(unaccented);
            while (um.find()) {
                if (ignoreOrgContext && isInsideOrganizationName(unaccented, um.start())) {
                    continue;
                }
                if (um.start() < bestPos) {
                    bestPos = um.start();
                    bestProvince = entry.canonicalProvince();
                }
                break;
            }
        }
        return bestProvince;
    }

    private static boolean isInsideOrganizationName(String text, int matchStart) {
        int lineStart = text.lastIndexOf('\n', Math.max(0, matchStart - 1)) + 1;
        String prefix = text.substring(lineStart, matchStart);
        return ORG_PREFIX_BEFORE_PROVINCE.matcher(prefix).find();
    }

    /**
     * Xác định ngành nghề chính dựa trên chức danh, kỹ năng và toàn văn CV.
     */
    public static String detectIndustry(List<String> skills, List<String> titles) {
        return detectIndustry(skills, titles, null);
    }

    public static String detectIndustry(List<String> skills, List<String> titles, String fullText) {
        String titlesText = titles != null ? String.join(" ", titles).toLowerCase(Locale.ROOT) : "";
        String skillsText = skills != null ? String.join(" ", skills).toLowerCase(Locale.ROOT) : "";
        String bodyText = fullText != null ? Normalizer.normalize(fullText, Normalizer.Form.NFC).toLowerCase(Locale.ROOT) : "";

        String bestIndustry = "Tổng hợp";
        int bestScore = 0;
        boolean tied = false;

        for (String industry : SUPPORTED_INDUSTRIES) {
            Map<String, Pattern> kwPatterns = INDUSTRY_KEYWORD_PATTERNS.get(industry);
            if (kwPatterns == null) continue;

            int score = 0;
            int distinctKeywords = 0;

            for (Map.Entry<String, Pattern> kwEntry : kwPatterns.entrySet()) {
                Pattern p = kwEntry.getValue();
                boolean inTitle = !titlesText.isBlank() && p.matcher(titlesText).find();
                boolean inSkill = !skillsText.isBlank() && p.matcher(skillsText).find();
                boolean inBody = !bodyText.isBlank() && p.matcher(bodyText).find();

                if (inTitle || inSkill || inBody) {
                    distinctKeywords++;
                    if (inTitle) score += 15;
                    else if (inSkill) score += 10;
                    else score += 5;
                }
            }

            // Yêu cầu ít nhất 2 từ khóa khác nhau để tránh nhiễu từ 1 từ khóa đơn lẻ
            if (distinctKeywords < 2) {
                continue;
            }

            if (score > bestScore) {
                bestScore = score;
                bestIndustry = industry;
                tied = false;
            } else if (score == bestScore && score > 0) {
                tied = true;
            }
        }

        if (tied || bestScore < 10) {
            return "Tổng hợp";
        }
        return bestIndustry;
    }

    public static String normalizeIndustryAlias(String industry) {
        if (industry == null || industry.isBlank()) return null;
        String low = industry.trim().toLowerCase(Locale.ROOT);
        if (low.contains("công nghệ thông tin") || low.equals("it") || low.equals("cntt")) return "Công nghệ thông tin";
        if (low.contains("marketing") || low.contains("truyền thông")) return "Marketing";
        if (low.contains("kinh doanh") || low.contains("bán hàng") || low.contains("sales")) return "Kinh doanh - Bán hàng";
        if (low.contains("kế toán") || low.contains("kiểm toán") || low.contains("tài chính")) return "Tài chính - Kế toán";
        if (low.contains("nhân sự") && !low.contains("hành chính")) return "Nhân sự";
        if (low.contains("hành chính") || low.contains("văn phòng")) return "Hành chính - Văn phòng";
        if (low.contains("thiết kế") || low.contains("đồ họa")) return "Thiết kế - Đồ họa";
        if (low.contains("giáo dục") || low.contains("đào tạo")) return "Giáo dục - Đào tạo";
        if (low.contains("logistics") || low.contains("xuất nhập khẩu")) return "Logistics - Xuất nhập khẩu";
        if (low.contains("xây dựng")) return "Xây dựng";
        if (low.contains("y tế") || low.contains("dược")) return "Y tế - Dược";
        if (low.contains("du lịch") || low.contains("nhà hàng") || low.contains("khách sạn")) return "Du lịch - Nhà hàng - Khách sạn";
        if (low.contains("sản xuất") || low.contains("vận hành")) return "Sản xuất - Vận hành";
        if (low.contains("luật") || low.contains("pháp lý") || low.contains("pháp chế")) return "Luật - Pháp lý";
        return industry.trim();
    }

    /**
     * Chấm điểm mức độ phù hợp ngành nghề (0..100) dùng làm fallback khi Python AI Service không khả dụng.
     */
    public static int scoreIndustry(
            String targetIndustry,
            List<String> skills,
            List<String> titles,
            String summary,
            String headline
    ) {
        String canonical = normalizeIndustryAlias(targetIndustry);
        if (canonical == null) return 0;
        Map<String, Pattern> kwPatterns = INDUSTRY_KEYWORD_PATTERNS.get(canonical);
        if (kwPatterns == null || kwPatterns.isEmpty()) return 0;

        StringBuilder corpus = new StringBuilder();
        if (skills != null) corpus.append(String.join(" ", skills)).append(" ");
        if (titles != null) corpus.append(String.join(" ", titles)).append(" ");
        if (summary != null) corpus.append(summary).append(" ");
        if (headline != null) corpus.append(headline).append(" ");
        String lowerCorpus = corpus.toString().toLowerCase(Locale.ROOT);
        if (lowerCorpus.isBlank()) return 0;

        int hits = 0;
        for (Pattern p : kwPatterns.values()) {
            if (p.matcher(lowerCorpus).find()) {
                hits++;
            }
        }
        if (hits == 0) return 0;
        return Math.min(100, 25 + hits * 15);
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
