package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationChannelSenderTest {

    private static final String KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private NotificationHttpClient httpClient;
    private NotificationChannelConfig channelConfig;
    private NotificationConfigCodec configCodec;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        httpClient = mock(NotificationHttpClient.class);
        objectMapper = new ObjectMapper();
        channelConfig = new NotificationChannelConfig(
                new NotificationUrlValidator(true), objectMapper);
        configCodec = new NotificationConfigCodec(objectMapper, new NotificationSecretCipher(KEY));
    }

    @Test
    void sendsWeComMarkdownMessage() {
        WeComNotificationSender sender = new WeComNotificationSender(
                channelConfig, new NotificationUrlValidator(true), httpClient);
        Map<String, Object> config = Map.of("webhook_url", "http://127.0.0.1/hook");
        when(httpClient.postForString(eq("http://127.0.0.1/hook"), any()))
                .thenReturn("{\"errcode\":0}");

        sender.send(source(NotificationChannelType.WECOM), config, message());

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(httpClient).postForString(eq("http://127.0.0.1/hook"), captor.capture());
        Map<?, ?> body = (Map<?, ?>) ((HttpEntity<?>) captor.getValue()).getBody();
        assertThat(body.get("msgtype")).isEqualTo("markdown");
        assertThat((String) ((Map<?, ?>) body.get("markdown")).get("content"))
                .contains("磁盘告警").contains("使用率 **95%**").contains("查看详情");
    }

    @Test
    void rejectsWeComErrorResponse() {
        WeComNotificationSender sender = new WeComNotificationSender(
                channelConfig, new NotificationUrlValidator(true), httpClient);
        when(httpClient.postForString(any(), any()))
                .thenReturn("{\"errcode\":40058,\"errmsg\":\"invalid webhook url\"}");

        assertThatThrownBy(() -> sender.send(source(NotificationChannelType.WECOM),
                Map.of("webhook_url", "http://127.0.0.1/hook"), message()))
                .isInstanceOf(NotificationDeliveryException.class)
                .hasMessageContaining("invalid webhook url");
    }

    @Test
    void sendsFeishuCardWithSignature() {
        FeishuNotificationSender sender = new FeishuNotificationSender(
                channelConfig, new NotificationUrlValidator(true), httpClient);
        when(httpClient.postForString(any(), any())).thenReturn("{\"code\":0}");
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("webhook_url", "http://127.0.0.1/feishu");
        config.put("sign_secret", "sign-secret");

        sender.send(source(NotificationChannelType.FEISHU), config, message());

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(httpClient).postForString(eq("http://127.0.0.1/feishu"), captor.capture());
        Map<?, ?> body = (Map<?, ?>) ((HttpEntity<?>) captor.getValue()).getBody();
        assertThat(body.get("msg_type")).isEqualTo("interactive");
        assertThat(body.get("timestamp")).isNotNull();
        assertThat(body.get("sign")).isNotNull();
        assertThat(body.get("card")).isNotNull();
    }

    @Test
    void rejectsFeishuErrorResponse() {
        FeishuNotificationSender sender = new FeishuNotificationSender(
                channelConfig, new NotificationUrlValidator(true), httpClient);
        when(httpClient.postForString(any(), any()))
                .thenReturn("{\"code\":19001,\"msg\":\"sign match fail\"}");

        assertThatThrownBy(() -> sender.send(source(NotificationChannelType.FEISHU),
                Map.of("webhook_url", "http://127.0.0.1/feishu"), message()))
                .isInstanceOf(NotificationDeliveryException.class)
                .hasMessageContaining("sign match fail");
    }

    @Test
    void rendersWebhookJsonTemplateAndHeaders() throws Exception {
        WebhookNotificationSender sender = new WebhookNotificationSender(
                channelConfig, configCodec, new NotificationUrlValidator(true), httpClient);
        Map<String, Object> config = Map.of(
                "url", "http://127.0.0.1/webhook",
                "headers", Map.of("X-Token", "token"),
                "body_template", "{\"text\":\"{title}\",\"link\":\"{link}\",\"extra\":\"{extra}\"}");
        when(httpClient.exchange(eq("http://127.0.0.1/webhook"), eq(HttpMethod.POST), any()))
                .thenReturn(ResponseEntity.ok("ok"));
        NotificationMessage message = message();
        message.setRequestVariables("{\"extra\":\"custom\"}");

        sender.send(source(NotificationChannelType.WEBHOOK), config, message);

        ArgumentCaptor<HttpEntity> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(httpClient).exchange(eq("http://127.0.0.1/webhook"), eq(HttpMethod.POST), captor.capture());
        HttpEntity<?> entity = captor.getValue();
        assertThat(entity.getHeaders().getFirst("X-Token")).isEqualTo("token");
        JsonNode body = objectMapper.readTree((String) entity.getBody());
        assertThat(body.path("text").asText()).isEqualTo("磁盘告警");
        assertThat(body.path("link").asText()).isEqualTo("https://zenvis.example.com/detail/1");
        assertThat(body.path("extra").asText()).isEqualTo("custom");
    }

    @Test
    void rejectsNon2xxWebhookResponse() {
        WebhookNotificationSender sender = new WebhookNotificationSender(
                channelConfig, configCodec, new NotificationUrlValidator(true), httpClient);
        when(httpClient.exchange(any(), any(), any()))
                .thenReturn(ResponseEntity.status(500).body("error"));

        assertThatThrownBy(() -> sender.send(source(NotificationChannelType.WEBHOOK),
                Map.of("url", "http://127.0.0.1/webhook",
                        "body_template", "{\"text\":\"{title}\"}"), message()))
                .isInstanceOf(NotificationDeliveryException.class)
                .hasMessageContaining("HTTP 500");
    }

    @Test
    void rejectsWebhookTemplateWithMissingVariable() {
        WebhookNotificationSender sender = new WebhookNotificationSender(
                channelConfig, configCodec, new NotificationUrlValidator(true), httpClient);

        assertThatThrownBy(() -> sender.send(source(NotificationChannelType.WEBHOOK),
                Map.of("url", "http://127.0.0.1/webhook",
                        "body_template", "{\"text\":\"{missing}\"}"), message()))
                .isInstanceOf(NotificationDeliveryException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void validatesEmailConfigBeforeSending() {
        EmailNotificationSender sender = new EmailNotificationSender(
                channelConfig, new NotificationMarkdownRenderer());

        assertThat(sender.type()).isEqualTo(NotificationChannelType.EMAIL);
        sender.validate(Map.of(
                "smtp_host", "smtp.example.com",
                "smtp_port", 25,
                "from_address", "robot@example.com",
                "to_addresses", java.util.List.of("a@example.com"),
                "security_mode", "STARTTLS"));
    }

    private NotificationSource source(NotificationChannelType type) {
        NotificationSource source = new NotificationSource();
        source.setId(5);
        source.setName("测试通知源");
        source.setType(type);
        source.setEnabled(true);
        return source;
    }

    private NotificationMessage message() {
        NotificationMessage message = new NotificationMessage();
        message.setId(1);
        message.setSourceId(5);
        message.setSourceName("测试通知源");
        message.setChannelType(NotificationChannelType.WECOM);
        message.setTitle("磁盘告警");
        message.setContent("使用率 **95%**");
        message.setSeverity(NotificationSeverity.WARNING);
        message.setLink("https://zenvis.example.com/detail/1");
        message.setRequestVariables("{}");
        return message;
    }
}
