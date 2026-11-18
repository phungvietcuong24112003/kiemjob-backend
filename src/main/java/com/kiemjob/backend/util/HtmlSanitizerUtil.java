package com.kiemjob.backend.util;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;

public final class HtmlSanitizerUtil {

    private static final Safelist SAFELIST = new Safelist()
            .addTags(
                    "p", "br", "strong", "b", "em", "i", "u", "s", "strike",
                    "h1", "h2", "h3", "ul", "ol", "li", "blockquote",
                    "table", "thead", "tbody", "tr", "th", "td", "span"
            )
            .addAttributes("a", "href", "target", "rel", "title")
            .addAttributes("span", "style")
            .addAttributes("p", "style")
            .addAttributes("h1", "style")
            .addAttributes("h2", "style")
            .addAttributes("h3", "style")
            .addAttributes("th", "style", "colspan", "rowspan")
            .addAttributes("td", "style", "colspan", "rowspan")
            .addProtocols("a", "href", "http", "https", "mailto", "tel");

    private HtmlSanitizerUtil() {}

    /**
     * Làm sạch mã HTML lưu vào database để ngăn chặn Stored XSS,
     * đồng thời bảo toàn định dạng văn bản phong phú (Tiptap).
     */
    public static String sanitize(String html) {
        if (html == null || html.isBlank()) {
            return null;
        }

        // Nếu nội dung là văn bản thuần không chứa thẻ HTML, trả về nguyên bản đã trim
        if (!html.contains("<") && !html.contains(">")) {
            return html.trim();
        }

        Document.OutputSettings outputSettings = new Document.OutputSettings();
        outputSettings.prettyPrint(false);

        String clean = Jsoup.clean(html, "", SAFELIST, outputSettings);

        // Đảm bảo tất cả thẻ <a> đều có target="_blank" và rel="noopener noreferrer"
        if (clean.contains("<a")) {
            Document doc = Jsoup.parseBodyFragment(clean);
            doc.outputSettings(outputSettings);
            for (Element a : doc.select("a")) {
                a.attr("target", "_blank");
                a.attr("rel", "noopener noreferrer");
            }
            clean = doc.body().html();
        }

        clean = clean.trim();
        // Nếu sau khi làm sạch chỉ còn thẻ rỗng như <p></p>
        if (clean.equals("<p></p>") || clean.equals("<p><br></p>") || clean.isEmpty()) {
            return null;
        }

        return clean;
    }
}
