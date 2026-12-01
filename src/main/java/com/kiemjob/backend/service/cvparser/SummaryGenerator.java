package com.kiemjob.backend.service.cvparser;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sinh đoạn văn tóm tắt chuyên môn khách quan theo mẫu câu chuẩn,
 * chỉ dựa trên dữ liệu đã trích xuất thực tế (không suy đoán/bịa đặt, bỏ câu thiếu dữ liệu).
 */
public class SummaryGenerator {

    private static final Map<String, String> SKILL_DISPLAY_NAMES = Map.ofEntries(
            Map.entry("spring boot", "Spring Boot"),
            Map.entry("aws", "AWS"),
            Map.entry("gcp", "GCP"),
            Map.entry("ci/cd", "CI/CD"),
            Map.entry("ui/ux", "UI/UX"),
            Map.entry("postgresql", "PostgreSQL"),
            Map.entry("mysql", "MySQL"),
            Map.entry("sql server", "SQL Server"),
            Map.entry("mongodb", "MongoDB"),
            Map.entry("node.js", "Node.js"),
            Map.entry("next.js", "Next.js"),
            Map.entry("nest.js", "Nest.js"),
            Map.entry("express.js", "Express.js"),
            Map.entry("javascript", "JavaScript"),
            Map.entry("typescript", "TypeScript"),
            Map.entry("c#", "C#"),
            Map.entry("c++", "C++"),
            Map.entry(".net", ".NET"),
            Map.entry("rest api", "REST API"),
            Map.entry("graphql", "GraphQL"),
            Map.entry("power bi", "Power BI"),
            Map.entry("sap", "SAP"),
            Map.entry("crm", "CRM"),
            Map.entry("seo", "SEO"),
            Map.entry("html", "HTML"),
            Map.entry("css", "CSS"),
            Map.entry("sql", "SQL"),
            Map.entry("php", "PHP")
    );

    public static String generateSummary(
            String candidateName,
            List<String> titles,
            Double yearsExperience,
            String seniority,
            List<String> skills,
            String educationLevel,
            String industry,
            String location
    ) {
        List<String> sentences = new ArrayList<>();

        String mainTitle = findFirstNonBlank(titles);
        String formattedTitle = mainTitle != null ? formatTitleDisplay(mainTitle) : null;

        boolean hasExp = yearsExperience != null && yearsExperience > 0.0;
        boolean hasIndustry = industry != null && !industry.isBlank() && !"Tổng hợp".equalsIgnoreCase(industry.trim());

        // 1. Câu mở đầu về định hướng / kinh nghiệm / ngành nghề
        if (hasExp || formattedTitle != null || hasIndustry) {
            StringBuilder intro = new StringBuilder("Ứng viên");
            if (formattedTitle != null) {
                intro.append(" định hướng vị trí ").append(formattedTitle);
            }
            if (hasExp) {
                intro.append(" với khoảng ").append(formatYears(yearsExperience)).append(" năm kinh nghiệm");
            } else if (formattedTitle != null && seniority != null && !"unknown".equalsIgnoreCase(seniority)) {
                String seniorityLabel = formatSeniorityDisplay(seniority);
                if (seniorityLabel != null) {
                    intro.append(" (Cấp bậc: ").append(seniorityLabel).append(")");
                }
            }
            if (hasIndustry) {
                intro.append(" trong lĩnh vực ").append(industry.trim());
            }
            intro.append(".");
            sentences.add(intro.toString());
        }

        // 2. Câu kỹ năng nổi bật (chỉ thêm khi có dữ liệu thật)
        List<String> cleanSkills = new ArrayList<>();
        if (skills != null) {
            for (String s : skills) {
                if (s != null && !s.isBlank()) {
                    cleanSkills.add(formatSkillDisplay(s.trim()));
                    if (cleanSkills.size() >= 5) break;
                }
            }
        }
        if (!cleanSkills.isEmpty()) {
            sentences.add("Các kỹ năng chuyên môn nổi bật gồm: " + String.join(", ", cleanSkills) + ".");
        }

        // 3. Câu học vấn (bỏ nếu "khac" hoặc không xác định)
        if (educationLevel != null && !educationLevel.isBlank() && !"khac".equalsIgnoreCase(educationLevel.trim())) {
            String eduDisplay = EducationParser.getEducationDisplayName(educationLevel);
            if (eduDisplay != null && !"Khác".equalsIgnoreCase(eduDisplay) && !"Chưa xác định".equalsIgnoreCase(eduDisplay)) {
                sentences.add("Trình độ học vấn ghi nhận: " + eduDisplay + ".");
            }
        }

        // 4. Địa điểm
        if (location != null && !location.isBlank()) {
            sentences.add("Khu vực làm việc: " + location.trim() + ".");
        }

        if (sentences.isEmpty()) {
            return "Hồ sơ ứng viên đang được hoàn thiện.";
        }
        return String.join(" ", sentences);
    }

    private static String findFirstNonBlank(List<String> list) {
        if (list == null) return null;
        for (String item : list) {
            if (item != null && !item.isBlank()) {
                return item.trim();
            }
        }
        return null;
    }

    private static String formatTitleDisplay(String title) {
        if (title == null || title.isBlank()) return "";
        String[] words = title.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    private static String formatSkillDisplay(String canonicalSkill) {
        String key = canonicalSkill.toLowerCase(Locale.ROOT);
        if (SKILL_DISPLAY_NAMES.containsKey(key)) {
            return SKILL_DISPLAY_NAMES.get(key);
        }
        return formatTitleDisplay(canonicalSkill);
    }

    private static String formatYears(double years) {
        if (Math.abs(years - Math.rint(years)) < 1e-6) {
            return String.valueOf((long) Math.rint(years));
        }
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.ROOT);
        symbols.setDecimalSeparator(',');
        DecimalFormat df = new DecimalFormat("0.#", symbols);
        return df.format(years);
    }

    private static String formatSeniorityDisplay(String seniority) {
        return switch (seniority.toLowerCase(Locale.ROOT).trim()) {
            case "intern" -> "Thực tập sinh / Intern";
            case "fresher" -> "Fresher / Mới tốt nghiệp";
            case "junior" -> "Junior";
            case "middle" -> "Middle";
            case "senior" -> "Senior";
            case "lead" -> "Lead";
            case "manager" -> "Quản lý / Manager";
            default -> null;
        };
    }
}
