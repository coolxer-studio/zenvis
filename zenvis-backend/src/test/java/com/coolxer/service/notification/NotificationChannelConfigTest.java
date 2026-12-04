package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.exception.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationChannelConfigTest {

    private final NotificationChannelConfig config = new NotificationChannelConfig(
            new NotificationUrlValidator(false), new ObjectMapper());

    @Test
    void normalizesEmailConfig() {
        Map<String, Object> normalized = config.normalize(NotificationChannelType.EMAIL, Map.of(
                "smtp_host", "smtp.example.com",
                "smtp_port", "465",
                "username", "robot@example.com",
                "password", "secret",
                "from_address", "robot@example.com",
                "to_addresses", "a@example.com, b@example.com",
                "security_mode", "ssl"
        ));

        assertThat(normalized.get("smtp_port")).isEqualTo(465);
        assertThat(normalized.get("security_mode")).isEqualTo("SSL");
        assertThat((List<String>) normalized.get("to_addresses"))
                .containsExactly("a@example.com", "b@example.com");
    }

    @Test
    void rejectsInvalidEmailConfig() {
        assertThatThrownBy(() -> config.normalize(NotificationChannelType.EMAIL, Map.of(
                "smtp_host", "smtp.example.com",
                "from_address", "robot@example.com",
                "to_addresses", ""
        ))).isInstanceOf(ApiException.class).hasMessageContaining("收件人");

        assertThatThrownBy(() -> config.normalize(NotificationChannelType.EMAIL, Map.of(
                "smtp_host", "smtp.example.com",
                "from_address", "not-an-email",
                "to_addresses", "a@example.com"
        ))).isInstanceOf(ApiException.class).hasMessageContaining("发件人地址");

        assertThatThrownBy(() -> config.normalize(NotificationChannelType.EMAIL, Map.of(
                "smtp_host", "smtp.example.com",
                "from_address", "robot@example.com",
                "to_addresses", "a@example.com",
                "security_mode", "PLAIN"
        ))).isInstanceOf(ApiException.class).hasMessageContaining("STARTTLS");
    }

    @Test
    void rejectsPrivateWebhookByDefaultAndAllowsWhenConfigured() {
        assertThatThrownBy(() -> config.normalize(NotificationChannelType.WECOM, Map.of(
                "webhook_url", "http://127.0.0.1/hook")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("内网");

        NotificationChannelConfig permissive = new NotificationChannelConfig(
                new NotificationUrlValidator(true), new ObjectMapper());
        assertThat(permissive.normalize(NotificationChannelType.WECOM, Map.of(
                "webhook_url", "http://127.0.0.1/hook")).get("webhook_url"))
                .isEqualTo("http://127.0.0.1/hook");
    }

    @Test
    void rejectsNonObjectWebhookBodyTemplate() {
        assertThatThrownBy(() -> config.normalize(NotificationChannelType.WEBHOOK, Map.of(
                "url", "https://example.com/hook",
                "body_template", "[1,2,3]")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("JSON 对象");
    }

    @Test
    void masksSecretsAndSensitiveHeaders() {
        Map<String, Object> email = config.mask(NotificationChannelType.EMAIL,
                Map.of("password", "real-secret", "from_address", "a@example.com"));
        assertThat(email.get("password")).isEqualTo("******");
        assertThat(email.get("from_address")).isEqualTo("a@example.com");

        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer token");
        headers.put("X-Trace", "trace-id");
        Map<String, Object> webhook = config.mask(NotificationChannelType.WEBHOOK, Map.of(
                "url", "https://example.com/hook/abc?token=xyz",
                "headers", headers));

        assertThat(String.valueOf(webhook.get("url")))
                .contains("******")
                .doesNotContain("abc")
                .doesNotContain("xyz");
        Map<?, ?> maskedHeaders = (Map<?, ?>) webhook.get("headers");
        assertThat(maskedHeaders.get("Authorization")).isEqualTo("******");
        assertThat(maskedHeaders.get("X-Trace")).isEqualTo("trace-id");
    }

    @Test
    void reusesExistingSecretsWhenMaskedOrBlank() {
        Map<String, Object> existing = Map.of(
                "password", "old-password",
                "webhook_url", "https://example.com/hook/old",
                "headers", Map.of("Authorization", "old-token"));

        Map<String, Object> merged = config.mergeSecrets(NotificationChannelType.EMAIL,
                Map.of("password", "******"), existing);
        assertThat(merged.get("password")).isEqualTo("old-password");

        Map<String, Object> mergedUrl = config.mergeSecrets(NotificationChannelType.WECOM,
                Map.of("webhook_url", "https://example.com/hook/******"), existing);
        assertThat(mergedUrl.get("webhook_url")).isEqualTo("https://example.com/hook/old");

        Map<String, Object> mergedHeaders = config.mergeSecrets(NotificationChannelType.WEBHOOK,
                Map.of("headers", Map.of("Authorization", "******")), existing);
        assertThat(((Map<?, ?>) mergedHeaders.get("headers")).get("Authorization"))
                .isEqualTo("old-token");
    }

    @Test
    void buildsChannelTargetSummary() {
        String summary = config.targetSummary(NotificationChannelType.EMAIL, Map.of(
                "to_addresses", List.of("a@example.com"),
                "cc_addresses", List.of("b@example.com")));

        assertThat(summary).contains("邮件").contains("a@example.com").contains("抄送");
    }
}
