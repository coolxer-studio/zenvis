package com.coolxer.service.notification;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationTriggerUrlResolverTest {

    @Test
    void resolvesRelativeTemplateWithPublicBase() {
        NotificationTriggerUrlResolver resolver =
                new NotificationTriggerUrlResolver("http://localhost:8090/");

        String url = resolver.resolve("/zenvis/send?source_id={source_id}&title={title}", 12);

        assertThat(url).isEqualTo("http://localhost:8090/zenvis/send?source_id=12&title={title}");
    }

    @Test
    void keepsRelativeUrlWithoutPublicBase() {
        NotificationTriggerUrlResolver resolver = new NotificationTriggerUrlResolver("");

        assertThat(resolver.resolve("/zenvis/send?source_id={source_id}", 7))
                .isEqualTo("/zenvis/send?source_id=7");
    }

    @Test
    void fallsBackToDefaultTemplate() {
        NotificationTriggerUrlResolver resolver = new NotificationTriggerUrlResolver("");

        assertThat(resolver.resolve(null, 9))
                .contains("/zenvis/api/v1/system/notification/message/send?source_id=9")
                .contains("title={title}");
    }

    @Test
    void buildsBearerCurlWithoutQueryPlaceholders() {
        NotificationTriggerUrlResolver resolver =
                new NotificationTriggerUrlResolver("http://localhost:8090");

        String curl = resolver.buildCurl("/zenvis/send?source_id={source_id}&title={title}", 3);

        assertThat(curl)
                .startsWith("curl -X POST 'http://localhost:8090/zenvis/send'")
                .contains("Authorization: Bearer <API_BEARER_TOKEN>")
                .contains("\"source_id\":3");
    }
}
