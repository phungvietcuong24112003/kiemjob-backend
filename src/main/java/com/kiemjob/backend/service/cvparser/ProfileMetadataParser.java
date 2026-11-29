package com.kiemjob.backend.service.cvparser;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Bóc tách địa điểm từ phần thông tin liên hệ và nhận diện ngành nghề chính từ kỹ năng/chức danh.
 */
public class ProfileMetadataParser {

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

    /**
     * Quét địa điểm chỉ trong khoảng 1000 ký tự đầu tiên của CV (khối thông tin liên hệ).
     */
    public static String extractLocation(String fullText) {
        if (fullText == null || fullText.isBlank()) {
            return null;
        }

        String headerBlock = fullText.substring(0, Math.min(1000, fullText.length())).toLowerCase();

        for (String province : PROVINCES) {
            String normProvince = province.toLowerCase();
            String regex = "(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(normProvince) + "(?![\\p{L}\\p{N}])";
            if (Pattern.compile(regex).matcher(headerBlock).find()) {
                return province;
            }

            // Hỗ trợ viết tắt TP.HCM / Sài Gòn
            if (province.equals("Hồ Chí Minh")) {
                if (Pattern.compile("(?i)\\b(?:tp\\.?\\s*hcm|tphcm|sài\\s*gòn|sai\\s*gon)\\b").matcher(headerBlock).find()) {
                    return "Hồ Chí Minh";
                }
            }
            // Hỗ trợ viết tắt Hà Nội / HN
            if (province.equals("Hà Nội")) {
                if (Pattern.compile("(?i)\\b(?:tp\\.?\\s*hà\\s*nội|ha\\s*noi)\\b").matcher(headerBlock).find()) {
                    return "Hà Nội";
                }
            }
        }

        return null;
    }

    /**
     * Xác định ngành nghề chính dựa trên các kỹ năng và chức danh nhận diện được.
     */
    public static String detectIndustry(List<String> skills, List<String> titles) {
        return detectIndustry(skills, titles, null);
    }

    public static String detectIndustry(List<String> skills, List<String> titles, String summaryText) {
        String bestIndustry = "Tổng hợp";
        int bestScore = 0;

        for (String industry : SUPPORTED_INDUSTRIES) {
            int score = scoreIndustry(industry, skills, titles, summaryText, null);
            if (score > bestScore) {
                bestScore = score;
                bestIndustry = industry;
            }
        }
        return bestScore >= 25 ? bestIndustry : "Tổng hợp";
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

    public static String normalizeIndustryAlias(String industry) {
        if (industry == null || industry.isBlank()) return null;
        String low = industry.trim().toLowerCase();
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
        List<String> keywords = INDUSTRY_KEYWORDS.get(canonical);
        if (keywords == null || keywords.isEmpty()) return 0;

        StringBuilder corpus = new StringBuilder();
        if (skills != null) corpus.append(String.join(" ", skills)).append(" ");
        if (titles != null) corpus.append(String.join(" ", titles)).append(" ");
        if (summary != null) corpus.append(summary).append(" ");
        if (headline != null) corpus.append(headline).append(" ");
        String lowerCorpus = corpus.toString().toLowerCase();
        if (lowerCorpus.isBlank()) return 0;

        int hits = 0;
        for (String kw : keywords) {
            String regex = "(?<![\\p{L}\\p{N}])" + Pattern.quote(kw) + "(?![\\p{L}\\p{N}])";
            if (Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(lowerCorpus).find()) {
                hits++;
            }
        }
        if (hits == 0) return 0;
        return Math.min(100, 25 + hits * 15);
    }
}
