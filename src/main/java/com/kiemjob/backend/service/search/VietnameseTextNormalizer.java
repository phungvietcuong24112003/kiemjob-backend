package com.kiemjob.backend.service.search;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Bộ chuẩn hóa văn bản tiếng Việt và token kỹ thuật dùng chung cho:
 * 1. Lập chỉ mục tài liệu tìm kiếm (job_post_search_docs)
 * 2. Chuẩn hóa từ khóa tìm kiếm của người dùng
 *
 * Đảm bảo xử lý đồng nhất: có dấu, không dấu, đ/Đ, viết liền, khoảng trắng thừa,
 * và bảo toàn các từ khóa kỹ thuật đặc biệt (C++, C#, .NET, Node.js, UI/UX...).
 */
public final class VietnameseTextNormalizer {

    private static final Pattern COMBINING_DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALNUM_TO_SPACE = Pattern.compile("[^a-z0-9]+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    // Bảo toàn các token kỹ thuật trước khi xóa dấu câu
    private static final List<TokenReplacement> TECH_TOKEN_REPLACEMENTS = List.of(
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])c\\+\\+(?![a-z0-9])"), " cpp "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])c\\s*#(?![a-z0-9])"), " csharp "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])c\\s+sharp(?![a-z0-9])"), " csharp "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])(?:asp\\.net|\\.net\\s*core|\\.net)(?![a-z0-9])"), " dotnet "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])node\\.js(?![a-z0-9])"), " nodejs "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])next\\.js(?![a-z0-9])"), " nextjs "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])nest\\.js(?![a-z0-9])"), " nestjs "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])react\\.js(?![a-z0-9])"), " reactjs "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])vue\\.js(?![a-z0-9])"), " vuejs "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])express\\.js(?![a-z0-9])"), " expressjs "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])ui\\s*[/\\-]\\s*ux(?![a-z0-9])"), " uiux "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])f\\s*&\\s*b(?![a-z0-9])"), " fb "),
            new TokenReplacement(Pattern.compile("(?i)(?<![a-z0-9])c\\s*&\\s*b(?![a-z0-9])"), " cb ")
    );

    private VietnameseTextNormalizer() {
    }

    /**
     * Chuẩn hóa văn bản về dạng chữ thường, không dấu (kể cả đ/Đ), giữ khoảng trắng đơn.
     * Ví dụ: "Công nghệ thông tin" -> "cong nghe thong tin"
     *        "C++ / .NET / UI/UX" -> "cpp dotnet uiux"
     */
    public static String fold(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }

        String text = input.trim();
        for (TokenReplacement tr : TECH_TOKEN_REPLACEMENTS) {
            text = tr.pattern().matcher(text).replaceAll(tr.replacement());
        }

        text = text.replace('đ', 'd').replace('Đ', 'D');
        text = Normalizer.normalize(text, Normalizer.Form.NFD);
        text = COMBINING_DIACRITICS.matcher(text).replaceAll("");
        text = text.toLowerCase(Locale.ROOT);
        text = NON_ALNUM_TO_SPACE.matcher(text).replaceAll(" ");
        text = MULTI_SPACE.matcher(text).replaceAll(" ").trim();
        return text;
    }

    /**
     * Chuẩn hóa về dạng viết liền không dấu, không khoảng trắng.
     * Ví dụ: "Công nghệ thông tin" -> "congnghethongtin"
     */
    public static String compact(String input) {
        String folded = fold(input);
        return folded.isEmpty() ? "" : folded.replace(" ", "");
    }

    /**
     * Tạo chuỗi tsquery dạng AND cho 1 cụm từ đã chuẩn hóa.
     * Ví dụ: "java backend" -> "(java & backend)"
     */
    public static String toAndTsQuery(String foldedPhrase) {
        if (foldedPhrase == null || foldedPhrase.isBlank()) {
            return "";
        }
        List<String> tokens = Arrays.stream(foldedPhrase.split("\\s+"))
                .map(String::trim)
                .filter(t -> !t.isEmpty())
                .toList();
        if (tokens.isEmpty()) {
            return "";
        }
        if (tokens.size() == 1) {
            return tokens.get(0);
        }
        return "(" + String.join(" & ", tokens) + ")";
    }

    /**
     * Tạo chuỗi tsquery dạng PHRASE (<->) cho khớp cụm từ liền kề trong tiêu đề.
     * Ví dụ: "spring boot" -> "(spring <-> boot)"
     */
    public static String toPhraseTsQuery(String foldedPhrase) {
        if (foldedPhrase == null || foldedPhrase.isBlank()) {
            return "";
        }
        List<String> tokens = Arrays.stream(foldedPhrase.split("\\s+"))
                .map(String::trim)
                .filter(t -> !t.isEmpty())
                .toList();
        if (tokens.isEmpty()) {
            return "";
        }
        if (tokens.size() == 1) {
            return tokens.get(0);
        }
        return "(" + String.join(" <-> ", tokens) + ")";
    }

    /**
     * Ghép nhiều cụm từ thành biểu thức OR cho to_tsquery('simple', ...).
     */
    public static String toOrTsQuery(List<String> foldedPhrases) {
        if (foldedPhrases == null || foldedPhrases.isEmpty()) {
            return "";
        }
        return foldedPhrases.stream()
                .map(VietnameseTextNormalizer::toAndTsQuery)
                .filter(q -> !q.isEmpty())
                .distinct()
                .collect(Collectors.joining(" | "));
    }

    private record TokenReplacement(Pattern pattern, String replacement) {
    }
}
