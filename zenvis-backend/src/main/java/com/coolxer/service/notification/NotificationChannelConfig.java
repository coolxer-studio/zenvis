package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 通知渠道配置的规范化、校验、脱敏和密钥沿用。
 */
@Component
public class NotificationChannelConfig {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");
    private static final Pattern SECRET_KEY_PATTERN = Pattern.compile(
            "(?i).*(password|passwd|pwd|token|secret|api[_-]?key|access[_-]?key|authorization).*");
    private static final String MASK = "******";

    private final NotificationUrlValidator urlValidator;
    private final ObjectMapper objectMapper;

    public NotificationChannelConfig(NotificationUrlValidator urlValidator, ObjectMapper objectMapper) {
        this.urlValidator = urlValidator;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> normalize(NotificationChannelType type, Map<String, Object> raw) {
        if (type == null) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "通知渠道类型不能为空");
        }
        Map<String, Object> input = raw == null ? Map.of() : raw;
        Map<String, Object> config = new LinkedHashMap<>();
        switch (type) {
            case EMAIL -> {
                putText(config, input, "smtp_host");
                putText(config, input, "username");
                putText(config, input, "password");
                putText(config, input, "from_address");
                putText(config, input, "from_name");
                config.put("smtp_port", normalizePort(input.get("smtp_port")));
                config.put("to_addresses", normalizeAddressList(input.get("to_addresses")));
                config.put("cc_addresses", normalizeAddressList(input.get("cc_addresses")));
                String securityMode = text(input.get("security_mode"));
                config.put("security_mode", securityMode == null
                        ? "STARTTLS" : securityMode.toUpperCase(Locale.ROOT));
            }
            case WECOM -> putText(config, input, "webhook_url");
            case FEISHU -> {
                putText(config, input, "webhook_url");
                putText(config, input, "sign_secret");
            }
            case WEBHOOK -> {
                putText(config, input, "url");
                config.put("headers", normalizeHeaders(input.get("headers")));
                Object bodyTemplate = input.get("body_template");
                if (bodyTemplate instanceof String text) {
                    config.put("body_template", text.trim());
                } else if (bodyTemplate != null) {
                    try {
                        config.put("body_template", objectMapper.writeValueAsString(bodyTemplate));
                    } catch (JsonProcessingException e) {
                        throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                                "Webhook 请求体模板不是合法 JSON");
                    }
                }
            }
            default -> throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "不支持的通知渠道类型");
        }
        validate(type, config);
        return config;
    }

    public void validate(NotificationChannelType type, Map<String, Object> config) {
        if (type == null || config == null) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "通知渠道配置不能为空");
        }
        switch (type) {
            case EMAIL -> validateEmail(config);
            case WECOM -> urlValidator.validate(requiredText(config, "webhook_url", "企业微信 Webhook 地址"));
            case FEISHU -> {
                urlValidator.validate(requiredText(config, "webhook_url", "飞书 Webhook 地址"));
                String signSecret = text(config.get("sign_secret"));
                if (signSecret != null && signSecret.length() > 256) {
                    throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                            "飞书签名密钥不能超过256个字符");
                }
            }
            case WEBHOOK -> validateWebhook(config);
            default -> throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "不支持的通知渠道类型");
        }
    }

    public Map<String, Object> mask(NotificationChannelType type, Map<String, Object> config) {
        Map<String, Object> masked = new LinkedHashMap<>(config == null ? Map.of() : config);
        switch (type) {
            case EMAIL -> maskValue(masked, "password");
            case WECOM -> maskUrlValue(masked, "webhook_url");
            case FEISHU -> {
                maskUrlValue(masked, "webhook_url");
                maskValue(masked, "sign_secret");
            }
            case WEBHOOK -> {
                maskUrlValue(masked, "url");
                Object headers = masked.get("headers");
                if (headers instanceof Map<?, ?> map) {
                    Map<String, Object> maskedHeaders = new LinkedHashMap<>();
                    map.forEach((key, value) -> maskedHeaders.put(String.valueOf(key),
                            SECRET_KEY_PATTERN.matcher(String.valueOf(key)).matches() ? MASK : value));
                    masked.put("headers", maskedHeaders);
                }
            }
            default -> {
            }
        }
        return masked;
    }

    public Map<String, Object> mergeSecrets(NotificationChannelType type,
                                            Map<String, Object> incoming,
                                            Map<String, Object> existing) {
        Map<String, Object> safeExisting = existing == null ? Map.of() : existing;
        Map<String, Object> merged = new LinkedHashMap<>(incoming == null ? Map.of() : incoming);
        switch (type) {
            case EMAIL -> restoreSecret(merged, safeExisting, "password");
            case WECOM -> restoreUrl(merged, safeExisting, "webhook_url");
            case FEISHU -> {
                restoreUrl(merged, safeExisting, "webhook_url");
                restoreSecret(merged, safeExisting, "sign_secret");
            }
            case WEBHOOK -> {
                restoreUrl(merged, safeExisting, "url");
                Object incomingHeaders = merged.get("headers");
                Object existingHeaders = safeExisting.get("headers");
                if (incomingHeaders instanceof Map<?, ?> incomingMap
                        && existingHeaders instanceof Map<?, ?> existingMap) {
                    Map<String, Object> headers = new LinkedHashMap<>();
                    incomingMap.forEach((key, value) -> {
                        String name = String.valueOf(key);
                        Object existingValue = existingMap.get(name);
                        if (isMasked(value) && existingValue != null) {
                            headers.put(name, existingValue);
                        } else {
                            headers.put(name, value);
                        }
                    });
                    merged.put("headers", headers);
                }
            }
            default -> {
            }
        }
        return merged;
    }

    public List<String> sensitiveValues(NotificationChannelType type, Map<String, Object> config) {
        List<String> values = new ArrayList<>();
        if (config == null) {
            return values;
        }
        addSecret(values, config.get("password"));
        addSecret(values, config.get("sign_secret"));
        addSecret(values, config.get("webhook_url"));
        addSecret(values, config.get("url"));
        Object headers = config.get("headers");
        if (headers instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                if (SECRET_KEY_PATTERN.matcher(String.valueOf(key)).matches()) {
                    addSecret(values, value);
                }
            });
        }
        return values;
    }

    public String targetSummary(NotificationChannelType type, Map<String, Object> config) {
        return switch (type) {
            case EMAIL -> {
                List<String> to = stringList(config.get("to_addresses"));
                List<String> cc = stringList(config.get("cc_addresses"));
                String summary = "邮件 · " + String.join(", ", to);
                if (!cc.isEmpty()) {
                    summary += " · 抄送 " + String.join(", ", cc);
                }
                yield truncate(summary, 500);
            }
            case WECOM -> "企业微信 · " + host(config.get("webhook_url"));
            case FEISHU -> "飞书 · " + host(config.get("webhook_url"));
            case WEBHOOK -> "Webhook · " + host(config.get("url"));
        };
    }

    public String textValue(Map<String, Object> config, String key) {
        return text(config.get(key));
    }

    public List<String> stringList(Object value) {
        if (value instanceof Collection<?> collection) {
            return collection.stream()
                    .map(this::text)
                    .filter(StringUtils::hasText)
                    .toList();
        }
        String text = text(value);
        if (text == null) {
            return List.of();
        }
        return List.of(text.split("\\s*[,;\\n]\\s*")).stream()
                .filter(StringUtils::hasText)
                .toList();
    }

    private void validateEmail(Map<String, Object> config) {
        requiredText(config, "smtp_host", "SMTP 主机");
        Integer port = integer(config.get("smtp_port"));
        if (port == null || port < 1 || port > 65535) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "SMTP 端口必须在 1-65535 之间");
        }
        String fromAddress = requiredText(config, "from_address", "发件人地址");
        validateEmailAddress(fromAddress, "发件人地址");
        List<String> to = stringList(config.get("to_addresses"));
        if (to.isEmpty()) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "收件人不能为空");
        }
        to.forEach(address -> validateEmailAddress(address, "收件人地址"));
        stringList(config.get("cc_addresses")).forEach(address -> validateEmailAddress(address, "抄送地址"));
        String securityMode = text(config.get("security_mode"));
        if (securityMode == null || !Set.of("STARTTLS", "SSL", "NONE").contains(securityMode)) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "邮件安全模式仅支持 STARTTLS、SSL 或 NONE");
        }
        String username = text(config.get("username"));
        String password = text(config.get("password"));
        if (username != null && password == null) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(),
                    "配置 SMTP 用户名时必须填写密码");
        }
    }

    private void validateWebhook(Map<String, Object> config) {
        urlValidator.validate(requiredText(config, "url", "Webhook 地址"));
        Object headers = config.get("headers");
        if (headers instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                String name = String.valueOf(key);
                String headerValue = text(value);
                if (name.isBlank() || headerValue == null || headerValue.contains("\r")
                        || headerValue.contains("\n")) {
                    throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                            "Webhook Header 名称或值不合法");
                }
            });
        }
        String template = requiredText(config, "body_template", "Webhook 请求体模板");
        try {
            JsonNode node = objectMapper.readTree(template);
            if (node == null || !node.isObject()) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "Webhook 请求体模板必须是 JSON 对象");
            }
        } catch (JsonProcessingException e) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "Webhook 请求体模板不是合法 JSON");
        }
    }

    private void maskValue(Map<String, Object> config, String key) {
        Object value = config.get(key);
        if (value instanceof String text && !text.isBlank()) {
            config.put(key, MASK);
        }
    }

    private void maskUrlValue(Map<String, Object> config, String key) {
        Object value = config.get(key);
        if (value instanceof String text && !text.isBlank()) {
            config.put(key, maskUrl(text));
        }
    }

    private void restoreSecret(Map<String, Object> incoming,
                               Map<String, Object> existing,
                               String key) {
        Object oldValue = existing.get(key);
        if (isMasked(incoming.get(key)) || !StringUtils.hasText(text(incoming.get(key)))) {
            if (StringUtils.hasText(text(oldValue))) {
                incoming.put(key, oldValue);
            } else {
                incoming.remove(key);
            }
        }
    }

    private void restoreUrl(Map<String, Object> incoming,
                            Map<String, Object> existing,
                            String key) {
        String value = text(incoming.get(key));
        if (value == null || value.contains(MASK)) {
            Object oldValue = existing.get(key);
            if (StringUtils.hasText(text(oldValue))) {
                incoming.put(key, oldValue);
            } else {
                incoming.remove(key);
            }
        }
    }

    private boolean isMasked(Object value) {
        String text = text(value);
        return text == null || text.isBlank() || MASK.equals(text) || text.contains(MASK);
    }

    private String maskUrl(String value) {
        try {
            URI uri = URI.create(value);
            String path = uri.getRawPath();
            if (path != null && path.length() > 1) {
                int index = path.lastIndexOf('/');
                if (index >= 0 && index < path.length() - 1) {
                    path = path.substring(0, index + 1) + MASK;
                }
            }
            String query = uri.getRawQuery();
            if (query != null && !query.isBlank()) {
                query = query.replaceAll("([^&=]+)=([^&]*)", "$1=" + MASK);
            }
            StringBuilder result = new StringBuilder();
            result.append(uri.getScheme()).append("://").append(uri.getRawAuthority());
            if (path != null) {
                result.append(path);
            }
            if (query != null && !query.isBlank()) {
                result.append('?').append(query);
            }
            return result.toString();
        } catch (Exception e) {
            return MASK;
        }
    }

    private String host(Object value) {
        try {
            URI uri = URI.create(text(value));
            return uri.getHost() == null ? MASK : uri.getHost();
        } catch (Exception e) {
            return MASK;
        }
    }

    private void addSecret(List<String> values, Object value) {
        String text = text(value);
        if (text != null && text.length() >= 4) {
            values.add(text);
        }
    }

    private void putText(Map<String, Object> target,
                         Map<String, Object> source,
                         String key) {
        String value = text(source.get(key));
        if (value != null) {
            target.put(key, value);
        }
    }

    private String requiredText(Map<String, Object> config, String key, String label) {
        String value = text(config.get(key));
        if (!StringUtils.hasText(value)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), label + "不能为空");
        }
        return value;
    }

    private void validateEmailAddress(String address, String label) {
        if (!EMAIL_PATTERN.matcher(address).matches()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), label + "格式不正确");
        }
    }

    private List<String> normalizeAddressList(Object value) {
        return stringList(value);
    }

    private Integer normalizePort(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return 25;
        }
        return integer(value);
    }

    private Map<String, Object> normalizeHeaders(Object value) {
        Map<String, Object> headers = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, headerValue) -> {
                String name = text(key);
                if (name != null && !name.isBlank()) {
                    headers.put(name, headerValue);
                }
            });
        }
        return headers;
    }

    private Integer integer(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? null : Integer.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
