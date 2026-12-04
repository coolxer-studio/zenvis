package com.coolxer.service.notification;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationMarkdownRendererTest {

    private final NotificationMarkdownRenderer renderer = new NotificationMarkdownRenderer();

    @Test
    void rendersMarkdownAndCleansUnsafeHtml() {
        String html = renderer.toHtml("# 标题\n\n<script>alert(1)</script>\n\n**加粗**");

        assertThat(html).contains("<h1>").contains("<strong>加粗</strong>");
        assertThat(html).doesNotContain("<script");
    }

    @Test
    void rendersGfmTables() {
        String html = renderer.toHtml("| A | B |\n| --- | --- |\n| 1 | 2 |");

        assertThat(html).contains("<table>").contains("<td>1</td>");
    }

    @Test
    void rendersPlainTextForMailAlternative() {
        String text = renderer.toPlainText("# 标题\n\n**加粗** 与 [链接](https://example.com)");

        assertThat(text).contains("标题").contains("加粗").contains("https://example.com");
        assertThat(text).doesNotContain("**");
    }
}
