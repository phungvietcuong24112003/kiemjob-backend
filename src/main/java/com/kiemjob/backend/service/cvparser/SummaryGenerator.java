package com.kiemjob.backend.service.cvparser;

import java.util.List;

/**
 * Sinh đoạn văn tóm tắt chuyên môn khách quan theo mẫu câu chuẩn,
 * chỉ dựa trên dữ liệu đã trích xuất thực tế (không suy đoán/bịa đặt).
 */
public class SummaryGenerator {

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
        StringBuilder sb = new StringBuilder();

        // 1. Chức danh đại diện
        String mainTitle = (titles != null && !titles.isEmpty())
                ? titles.get(0)
                : "Chuyên viên chuyên môn";

        // Viết hoa chữ cái đầu
        mainTitle = Character.toUpperCase(mainTitle.charAt(0)) + mainTitle.substring(1);

        // 2. Kỹ năng nổi bật (tối đa 5 kỹ năng)
        String skillsText = "Đang cập nhật";
        if (skills != null && !skills.isEmpty()) {
            List<String> topSkills = skills.subList(0, Math.min(5, skills.size()));
            skillsText = String.join(", ", topSkills);
        }

        // 3. Tên trình độ học vấn hiển thị
        String eduDisplay = EducationParser.getEducationDisplayName(educationLevel);

        // 4. Mẫu câu
        if (yearsExperience != null && yearsExperience > 0.0) {
            sb.append("Ứng viên có định hướng chuyên môn về ").append(mainTitle)
              .append(" với khoảng ").append(yearsExperience).append(" năm kinh nghiệm thực tế")
              .append(" trong lĩnh vực ").append(industry != null ? industry : "chuyên môn").append(". ")
              .append("Các kỹ năng chuyên môn nổi bật gồm: ").append(skillsText).append(". ")
              .append("Trình độ học vấn ghi nhận: ").append(eduDisplay).append(".");
        } else {
            String seniorityDisplay = "fresher".equalsIgnoreCase(seniority) ? "Fresher / Mới tốt nghiệp" : "Nhân sự tiềm năng";
            sb.append("Ứng viên định hướng phát triển vị trí ").append(mainTitle)
              .append(" (Cấp bậc: ").append(seniorityDisplay).append("). ")
              .append("Hồ sơ thể hiện nền tảng vững chắc về các kỹ năng: ").append(skillsText).append(". ")
              .append("Trình độ học vấn: ").append(eduDisplay).append(".");
        }

        if (location != null && !location.isBlank()) {
            sb.append(" Khu vực làm việc: ").append(location).append(".");
        }

        return sb.toString();
    }
}
