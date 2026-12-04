package com.coolxer.service.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

/**
 * 通知渠道专用的 HTTP 客户端，避免与平台通用 RestTemplate Bean 冲突。
 */
@Component
public class NotificationHttpClient {

    private final RestTemplate restTemplate;

    public NotificationHttpClient(
            @Value("${app.notification.request-timeout-ms:10000}") int timeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        int effectiveTimeout = Math.max(timeoutMs, 1000);
        factory.setConnectTimeout(effectiveTimeout);
        factory.setReadTimeout(effectiveTimeout);
        this.restTemplate = new RestTemplate(factory);
    }

    public String postForString(String url, Object body) {
        return restTemplate.postForObject(url, body, String.class);
    }

    public ResponseEntity<String> exchange(String url, HttpMethod method, HttpEntity<?> requestEntity) {
        return restTemplate.exchange(url, method, requestEntity, String.class);
    }
}
