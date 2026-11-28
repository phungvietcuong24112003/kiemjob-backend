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
        int itCount = 0;
        int accountingCount = 0;
        int salesCount = 0;
        int marketingCount = 0;

        Set<String> allTokens = new HashSet<>();
        if (skills != null) allTokens.addAll(skills);
        if (titles != null) allTokens.addAll(titles);

        for (String token : allTokens) {
            String t = token.toLowerCase();
            if (t.matches(".*(java|python|react|node|spring|docker|sql|developer|engineer|devops|data|tester).*")) {
                itCount++;
            } else if (t.matches(".*(kế toán|thuế|misa|báo cáo tài chính|kiểm toán|fast|bravo).*")) {
                accountingCount++;
            } else if (t.matches(".*(sales|b2b|b2c|kinh doanh|bán hàng|đàm phán|telesales).*")) {
                salesCount++;
            } else if (t.matches(".*(marketing|seo|google ads|facebook ads|content|quảng cáo).*")) {
                marketingCount++;
            }
        }

        if (itCount >= accountingCount && itCount >= salesCount && itCount >= marketingCount && itCount > 0) {
            return "Công nghệ thông tin";
        }
        if (accountingCount >= itCount && accountingCount >= salesCount && accountingCount >= marketingCount && accountingCount > 0) {
            return "Kế toán / Kiểm toán";
        }
        if (salesCount >= itCount && salesCount >= accountingCount && salesCount >= marketingCount && salesCount > 0) {
            return "Kinh doanh / Bán hàng";
        }
        if (marketingCount > 0) {
            return "Marketing / Truyền thông";
        }

        return "Tổng hợp";
    }
}
