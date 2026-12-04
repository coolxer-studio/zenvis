package com.coolxer.service.notification;

import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.renderer.text.TextContentRenderer;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 通知 Markdown 转安全 HTML。
 */
@Component
public class NotificationMarkdownRenderer {

    private final Parser parser = Parser.builder()
            .extensions(List.of(TablesExtension.create()))
            .build();
    private final HtmlRenderer renderer = HtmlRenderer.builder()
            .extensions(List.of(TablesExtension.create()))
            .escapeHtml(true)
            .build();
    private final TextContentRenderer textRenderer = TextContentRenderer.builder().build();
    private final Safelist safelist = Safelist.relaxed()
            .addTags("table", "thead", "tbody", "tr", "th", "td", "pre", "code")
            .addAttributes("a", "href", "title", "target", "rel")
            .addProtocols("a", "href", "http", "https", "mailto");

    public String toHtml(String markdown) {
        String html = renderer.render(parser.parse(markdown == null ? "" : markdown));
        return Jsoup.clean(html, safelist);
    }

    public String toPlainText(String markdown) {
        return textRenderer.render(parser.parse(markdown == null ? "" : markdown));
    }
}
