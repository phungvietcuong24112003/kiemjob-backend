package com.kiemjob.backend.service.search;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VietnameseTextNormalizerTest {

    @Test
    void fold_handlesVietnameseDiacriticsAndDStroke() {
        assertEquals("cong nghe thong tin", VietnameseTextNormalizer.fold("Công nghệ thông tin"));
        assertEquals("da nang", VietnameseTextNormalizer.fold("Đà Nẵng"));
        assertEquals("thiet ke do hoa", VietnameseTextNormalizer.fold("Thiết Kế Đồ Họa"));
        assertEquals("dieu duong", VietnameseTextNormalizer.fold("Điều dưỡng"));
    }

    @Test
    void compact_removesAllSpaces() {
        assertEquals("congnghethongtin", VietnameseTextNormalizer.compact("Công nghệ thông tin"));
        assertEquals("ketoan", VietnameseTextNormalizer.compact("Kế toán"));
        assertEquals("nhansu", VietnameseTextNormalizer.compact("Nhân sự"));
        assertEquals("thietkedohoa", VietnameseTextNormalizer.compact("Thiết kế đồ họa"));
    }

    @Test
    void fold_preservesSpecialTechTokens() {
        assertEquals("cpp developer", VietnameseTextNormalizer.fold("C++ Developer"));
        assertEquals("csharp dotnet developer", VietnameseTextNormalizer.fold("C# / .NET Developer"));
        assertEquals("nodejs backend", VietnameseTextNormalizer.fold("Node.js Backend"));
        assertEquals("uiux designer", VietnameseTextNormalizer.fold("UI/UX Designer"));
    }

    @Test
    void tsQueryBuilders_formatSafely() {
        assertEquals("(java & backend)", VietnameseTextNormalizer.toAndTsQuery("java backend"));
        assertEquals("(spring <-> boot)", VietnameseTextNormalizer.toPhraseTsQuery("spring boot"));
        assertEquals("(java & backend) | (spring & boot)", VietnameseTextNormalizer.toOrTsQuery(List.of("java backend", "spring boot")));
    }
}
