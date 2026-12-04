package com.coolxer.service.notification;

import com.coolxer.commons.exception.ApiException;
import com.coolxer.model.system.validation.NotificationLinkRequest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationLinkRendererTest {

    @Test
    void rendersAbsoluteLinkDirectly() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        String link = renderer.render(request(null, null, Map.of()), null);

        assertThat(link).isNull();
        assertThat(renderer.render(request("https://example.com/detail?id=1", null, Map.of()), null))
                .isEqualTo("https://example.com/detail?id=1");
    }

    @Test
    void resolvesRelativeLinkAgainstPublicBaseUrl() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        assertThat(renderer.render(request("/retrieval?id=1", null, Map.of()), null))
                .isEqualTo("https://zenvis.example.com/retrieval?id=1");
    }

    @Test
    void rejectsRelativeLinkWithoutPublicBaseUrl() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("");

        assertThatThrownBy(() -> renderer.render(request("/retrieval", null, Map.of()), null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("ZENVIS_PUBLIC_BASE_URL");
    }

    @Test
    void encodesTemplateVariablesWithUtf8() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        String link = renderer.render(request(null, "/search?q={keyword}&id={id}",
                Map.of("keyword", "华东 区", "id", "a/b")), null);

        assertThat(link).isEqualTo(
                "https://zenvis.example.com/search?q=%E5%8D%8E%E4%B8%9C%20%E5%8C%BA&id=a%2Fb");
    }

    @Test
    void requestTemplateOverridesSourceTemplate() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        String link = renderer.render(request(null, "/request/{id}", Map.of("id", "2")),
                "/source/{id}");

        assertThat(link).isEqualTo("https://zenvis.example.com/request/2");
    }

    @Test
    void usesSourceTemplateWhenRequestTemplateMissing() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        String link = renderer.render(request(null, null, Map.of("id", "3")), "/source/{id}");

        assertThat(link).isEqualTo("https://zenvis.example.com/source/3");
    }

    @Test
    void rejectsMissingTemplateVariable() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        assertThatThrownBy(() -> renderer.render(request(null, "/detail/{missing}", Map.of()), null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void rejectsLinkAndTemplateTogether() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        assertThatThrownBy(() -> renderer.render(
                request("https://example.com", "/detail/{id}", Map.of("id", "1")), null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("不能同时传入");
    }

    @Test
    void rejectsUnsafeProtocols() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        assertThatThrownBy(() -> renderer.render(request("javascript:alert(1)", null, Map.of()), null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("http/https");
        assertThatThrownBy(() -> renderer.validateTemplate("file:///etc/passwd"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("http/https");
    }

    @Test
    void rejectsMalformedTemplatePlaceholder() {
        NotificationLinkRenderer renderer = new NotificationLinkRenderer("https://zenvis.example.com");

        assertThatThrownBy(() -> renderer.validateTemplate("/detail/{1bad}"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("占位符");
    }

    private NotificationLinkRequest request(String link, String template, Map<String, String> variables) {
        return new TestLinkRequest(link, template, variables);
    }

    private record TestLinkRequest(String link, String linkTemplate,
                                   Map<String, String> variables) implements NotificationLinkRequest {

        @Override
        public String getLink() {
            return link;
        }

        @Override
        public String getLinkTemplate() {
            return linkTemplate;
        }

        @Override
        public Map<String, String> getVariables() {
            return variables;
        }
    }
}
