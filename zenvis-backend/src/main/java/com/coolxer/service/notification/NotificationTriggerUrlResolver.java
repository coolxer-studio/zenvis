package com.coolxer.service.notification;

import com.coolxer.commons.constant.NotificationConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 通知源发送接口地址模板渲染。
 */
@Component
public class NotificationTriggerUrlResolver {

    private final String publicBaseUrl;

    public NotificationTriggerUrlResolver(
            @Value("${app.notification.public-base-url:}") String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
    }

    public String resolve(String template, Integer sourceId) {
        String value = template == null || template.isBlank()
                ? NotificationConstants.DEFAULT_TRIGGER_TEMPLATE : template.trim();
        value = value.replace("{source_id}", String.valueOf(sourceId));
        if (!publicBaseUrl.isEmpty() && value.startsWith("/")) {
            return trimTrailingSlash(publicBaseUrl) + value;
        }
        return value;
    }

    public String buildCurl(String template, Integer sourceId) {
        String url = resolve(template, sourceId);
        int queryIndex = url.indexOf('?');
        String endpoint = queryIndex >= 0 ? url.substring(0, queryIndex) : url;
        return "curl -X POST '" + endpoint + "' \\\n"
                + "  -H 'Authorization: Bearer <API_BEARER_TOKEN>' \\\n"
                + "  -H 'Content-Type: application/json' \\\n"
                + "  -d '{\"source_id\":" + sourceId
                + ",\"title\":\"标题\",\"content\":\"正文\",\"severity\":\"INFO\"}'";
    }

    private String trimTrailingSlash(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }
}
