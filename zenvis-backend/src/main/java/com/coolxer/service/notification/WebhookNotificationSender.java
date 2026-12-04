package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.configuration.JacksonConfig;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通用 JSON Webhook 通知。
 */
@Component
public class WebhookNotificationSender implements NotificationChannelSender {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z_][A-Za-z0-9_]*)}");

    private final NotificationChannelConfig channelConfig;
    private final NotificationConfigCodec configCodec;
    private final NotificationUrlValidator urlValidator;
    private final NotificationHttpClient httpClient;

    public WebhookNotificationSender(NotificationChannelConfig channelConfig,
                                     NotificationConfigCodec configCodec,
                                     NotificationUrlValidator urlValidator,
                                     NotificationHttpClient httpClient) {
        this.channelConfig = channelConfig;
        this.configCodec = configCodec;
        this.urlValidator = urlValidator;
        this.httpClient = httpClient;
    }

    @Override
    public NotificationChannelType type() {
        return NotificationChannelType.WEBHOOK;
    }

    @Override
    public void validate(Map<String, Object> config) {
        channelConfig.validate(type(), config);
    }

    @Override
    public void send(NotificationSource source, Map<String, Object> config, NotificationMessage message) {
        String url = channelConfig.textValue(config, "url");
        urlValidator.validate(url);
        JsonNode body = buildBody(config, message);
        HttpHeaders headers = new HttpHeaders();
        Object headerConfig = config.get("headers");
        if (headerConfig instanceof Map<?, ?> map) {
            map.forEach((key, value) -> headers.set(String.valueOf(key), String.valueOf(value)));
        }
        if (!headers.containsKey(HttpHeaders.CONTENT_TYPE)) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        try {
            ResponseEntity<String> response = httpClient.exchange(
                    url, HttpMethod.POST, new HttpEntity<>(body.toString(), headers));
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new NotificationDeliveryException(
                        "Webhook 返回 HTTP " + response.getStatusCode().value());
            }
        } catch (NotificationDeliveryException e) {
            throw e;
        } catch (Exception e) {
            throw new NotificationDeliveryException("Webhook 请求失败：" + e.getMessage(), e);
        }
    }

    private JsonNode buildBody(Map<String, Object> config, NotificationMessage message) {
        String template = channelConfig.textValue(config, "body_template");
        JsonNode root;
        try {
            root = JacksonConfig.OBJECT_MAPPER.readTree(template);
        } catch (Exception e) {
            throw new NotificationDeliveryException("Webhook 请求体模板无法解析", e);
        }
        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("title", message.getTitle());
        variables.put("content", message.getContent());
        variables.put("link", message.getLink() == null ? "" : message.getLink());
        variables.put("severity", message.getSeverity() == null ? "" : message.getSeverity().name());
        variables.put("source_name", message.getSourceName());
        variables.put("message_id", message.getId() == null ? "" : String.valueOf(message.getId()));
        variables.put("created_at", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss")
                .format(message.getCreateTime() == null ? new Date() : message.getCreateTime()));
        variables.putAll(configCodec.decodeVariables(message.getRequestVariables()));
        return render(root, variables);
    }

    private JsonNode render(JsonNode node, Map<String, String> variables) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            ObjectNode source = (ObjectNode) node;
            ObjectNode target = JacksonConfig.OBJECT_MAPPER.createObjectNode();
            source.fields().forEachRemaining(entry -> {
                if (entry.getKey().contains("{") || entry.getKey().contains("}")) {
                    throw new NotificationDeliveryException("Webhook 模板变量不能用于 JSON 键名");
                }
                target.set(entry.getKey(), render(entry.getValue(), variables));
            });
            return target;
        }
        if (node.isArray()) {
            ArrayNode target = JacksonConfig.OBJECT_MAPPER.createArrayNode();
            node.forEach(item -> target.add(render(item, variables)));
            return target;
        }
        if (node.isTextual()) {
            return TextNode.valueOf(renderText(node.asText(), variables));
        }
        return node;
    }

    private String renderText(String template, Map<String, String> variables) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuffer rendered = new StringBuffer();
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!variables.containsKey(name)) {
                throw new NotificationDeliveryException("Webhook 模板缺少变量：" + name);
            }
            matcher.appendReplacement(rendered,
                    Matcher.quoteReplacement(variables.get(name)));
        }
        matcher.appendTail(rendered);
        return rendered.toString();
    }
}
