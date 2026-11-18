package com.kiemjob.backend.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HtmlSanitizerUtilTest {

    @Test
    @DisplayName("Nội dung văn bản thuần (không chứa thẻ HTML) được bảo toàn nguyên vẹn")
    void testPlaintextPreserved() {
        String input = "- Lập trình Java Spring Boot\n- Kiến thức SQL\n- Làm việc nhóm";
        String sanitized = HtmlSanitizerUtil.sanitize(input);
        assertEquals(input, sanitized);
    }

    @Test
    @DisplayName("Bảo toàn các thẻ HTML hợp lệ từ Tiptap: p, strong, em, h1, ul, li, table")
    void testAllowedTagsPreserved() {
        String input = "<h1>Tiêu đề</h1><p>Nội dung <strong>in đậm</strong> và <em>in nghiêng</em></p><ul><li>Ý 1</li><li>Ý 2</li></ul>";
        String sanitized = HtmlSanitizerUtil.sanitize(input);
        assertNotNull(sanitized);
        assertTrue(sanitized.contains("<h1>Tiêu đề</h1>"));
        assertTrue(sanitized.contains("<strong>in đậm</strong>"));
        assertTrue(sanitized.contains("<em>in nghiêng</em>"));
        assertTrue(sanitized.contains("<ul><li>Ý 1</li><li>Ý 2</li></ul>"));
    }

    @Test
    @DisplayName("Loại bỏ thẻ nguy hiểm như <script>, <iframe> và sự kiện onclick")
    void testDangerousTagsAndAttributesRemoved() {
        String input = "<p>Nội dung an toàn</p><script>alert('xss')</script><iframe src='https://evil.com'></iframe>";
        String sanitized = HtmlSanitizerUtil.sanitize(input);
        assertNotNull(sanitized);
        assertFalse(sanitized.contains("<script>"));
        assertFalse(sanitized.contains("alert"));
        assertFalse(sanitized.contains("<iframe>"));
        assertTrue(sanitized.contains("<p>Nội dung an toàn</p>"));
    }

    @Test
    @DisplayName("Thẻ <a> được bổ sung target=_blank và rel=noopener noreferrer, loại bỏ javascript: url")
    void testLinkSanitization() {
        String maliciousLink = "<a href=\"javascript:alert('pwned')\">Click me</a>";
        String sanitizedMalicious = HtmlSanitizerUtil.sanitize(maliciousLink);
        assertNotNull(sanitizedMalicious);
        assertFalse(sanitizedMalicious.contains("javascript:"));

        String normalLink = "<a href=\"https://kiemjob.com\">Trang chủ</a>";
        String sanitizedNormal = HtmlSanitizerUtil.sanitize(normalLink);
        assertNotNull(sanitizedNormal);
        assertTrue(sanitizedNormal.contains("target=\"_blank\""));
        assertTrue(sanitizedNormal.contains("rel=\"noopener noreferrer\""));
        assertTrue(sanitizedNormal.contains("href=\"https://kiemjob.com\""));
    }

    @Test
    @DisplayName("Chuỗi rỗng, null, hoặc chỉ chứa thẻ rỗng <p></p> trả về null")
    void testEmptyAndBlankReturnsNull() {
        assertNull(HtmlSanitizerUtil.sanitize(null));
        assertNull(HtmlSanitizerUtil.sanitize(""));
        assertNull(HtmlSanitizerUtil.sanitize("    "));
        assertNull(HtmlSanitizerUtil.sanitize("<p></p>"));
        assertNull(HtmlSanitizerUtil.sanitize("<p><br></p>"));
    }
}
