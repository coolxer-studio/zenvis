package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.configuration.JacksonConfig;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 企业微信群机器人通知。
 */
@Component
public class WeComNotificationSender implements NotificationChannelSender {

    private static final int MAX_CONTENT_BYTES = 4000;

    private final NotificationChannelConfig channelConfig;
    private final NotificationUrlValidator urlValidator;
    private final NotificationHttpClient httpClient;

    public WeComNotificationSender(NotificationChannelConfig channelConfig,
                                   NotificationUrlValidator urlValidator,
                                   NotificationHttpClient httpClient) {
        this.channelConfig = channelConfig;
        this.urlValidator = urlValidator;
        this.httpClient = httpClient;
    }

    @Override
    public NotificationChannelType type() {
        return NotificationChannelType.WECOM;
    }

    @Override
    public void validate(Map<String, Object> config) {
        channelConfig.validate(type(), config);
    }

    @Override
    public void send(NotificationSource source, Map<String, Object> config, NotificationMessage message) {
        String webhookUrl = channelConfig.textValue(config, "webhook_url");
        urlValidator.validate(webhookUrl);
        String content = buildMarkdown(message);
        if (content.getBytes(StandardCharsets.UTF_8).length > MAX_CONTENT_BYTES) {
            throw new NotificationDeliveryException("企业微信通知正文超过 4000 字节限制");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("msgtype", "markdown");
        body.put("markdown", Map.of("content", content));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String response;
        try {
            response = httpClient.postForString(webhookUrl, new HttpEntity<>(body, headers));
        } catch (Exception e) {
            throw new NotificationDeliveryException("企业微信请求失败：" + e.getMessage(), e);
        }
        validateResponse(response);
    }

    private String buildMarkdown(NotificationMessage message) {
        StringBuilder content = new StringBuilder();
        content.append("### ").append(message.getTitle()).append('\n');
        content.append(message.getContent());
        if (StringUtils.hasText(message.getLink())) {
            content.append("\n\n[查看详情](").append(message.getLink()).append(')');
        }
        return content.toString();
    }

    private void validateResponse(String response) {
        if (!StringUtils.hasText(response)) {
            throw new NotificationDeliveryException("企业微信返回空响应");
        }
        try {
            JsonNode root = JacksonConfig.OBJECT_MAPPER.readTree(response);
            int errcode = root.path("errcode").asInt(-1);
            if (errcode != 0) {
                throw new NotificationDeliveryException("企业微信返回错误："
                        + root.path("errmsg").asText("未知错误"));
            }
        } catch (NotificationDeliveryException e) {
            throw e;
        } catch (Exception e) {
            throw new NotificationDeliveryException("企业微信响应无法解析", e);
        }
    }
}
