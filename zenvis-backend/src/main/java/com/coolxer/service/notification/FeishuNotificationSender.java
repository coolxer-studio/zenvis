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

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 飞书群机器人通知。
 */
@Component
public class FeishuNotificationSender implements NotificationChannelSender {

    private final NotificationChannelConfig channelConfig;
    private final NotificationUrlValidator urlValidator;
    private final NotificationHttpClient httpClient;

    public FeishuNotificationSender(NotificationChannelConfig channelConfig,
                                   NotificationUrlValidator urlValidator,
                                   NotificationHttpClient httpClient) {
        this.channelConfig = channelConfig;
        this.urlValidator = urlValidator;
        this.httpClient = httpClient;
    }

    @Override
    public NotificationChannelType type() {
        return NotificationChannelType.FEISHU;
    }

    @Override
    public void validate(Map<String, Object> config) {
        channelConfig.validate(type(), config);
    }

    @Override
    public void send(NotificationSource source, Map<String, Object> config, NotificationMessage message) {
        String webhookUrl = channelConfig.textValue(config, "webhook_url");
        urlValidator.validate(webhookUrl);
        Map<String, Object> body = buildCard(message);
        String signSecret = channelConfig.textValue(config, "sign_secret");
        if (StringUtils.hasText(signSecret)) {
            String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
            body.put("timestamp", timestamp);
            body.put("sign", sign(timestamp, signSecret));
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String response;
        try {
            response = httpClient.postForString(webhookUrl, new HttpEntity<>(body, headers));
        } catch (Exception e) {
            throw new NotificationDeliveryException("飞书请求失败：" + e.getMessage(), e);
        }
        validateResponse(response);
    }

    private Map<String, Object> buildCard(NotificationMessage message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("msg_type", "interactive");
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("config", Map.of("wide_screen_mode", true));
        Map<String, Object> title = new LinkedHashMap<>();
        title.put("tag", "plain_text");
        title.put("content", message.getTitle());
        card.put("header", Map.of(
                "title", title,
                "template", "blue"
        ));
        List<Map<String, Object>> elements = new ArrayList<>();
        elements.add(Map.of(
                "tag", "div",
                "text", Map.of("tag", "lark_md", "content", message.getContent())
        ));
        if (StringUtils.hasText(message.getLink())) {
            elements.add(Map.of(
                    "tag", "action",
                    "actions", List.of(Map.of(
                            "tag", "button",
                            "text", Map.of("tag", "plain_text", "content", "查看详情"),
                            "url", message.getLink(),
                            "type", "primary"
                    ))
            ));
        }
        card.put("elements", elements);
        body.put("card", card);
        return body;
    }

    private String sign(String timestamp, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec((timestamp + "\n" + secret)
                    .getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(new byte[0]));
        } catch (Exception e) {
            throw new NotificationDeliveryException("飞书签名失败", e);
        }
    }

    private void validateResponse(String response) {
        if (!StringUtils.hasText(response)) {
            throw new NotificationDeliveryException("飞书返回空响应");
        }
        try {
            JsonNode root = JacksonConfig.OBJECT_MAPPER.readTree(response);
            JsonNode codeNode = root.has("code") ? root.get("code") : root.get("StatusCode");
            if (codeNode != null && !codeNode.isNull() && codeNode.asInt(0) != 0) {
                throw new NotificationDeliveryException("飞书返回错误："
                        + root.path("msg").asText(root.path("StatusMessage").asText("未知错误")));
            }
        } catch (NotificationDeliveryException e) {
            throw e;
        } catch (Exception e) {
            throw new NotificationDeliveryException("飞书响应无法解析", e);
        }
    }
}
