package com.coolxer.service.notification;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.model.system.validation.NotificationLinkRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通知链接模板渲染。
 */
@Component
public class NotificationLinkRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z_][A-Za-z0-9_]*)}");

    private final String publicBaseUrl;

    public NotificationLinkRenderer(@Value("${app.notification.public-base-url:}") String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
    }

    public String render(NotificationLinkRequest request, String sourceTemplate) {
        String directLink = trimToNull(request.getLink());
        String requestTemplate = trimToNull(request.getLinkTemplate());
        if (directLink != null && requestTemplate != null) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "通知链接 link 与 link_template 不能同时传入");
        }
        if (directLink != null) {
            return resolveAndValidate(directLink);
        }
        String template = requestTemplate == null ? trimToNull(sourceTemplate) : requestTemplate;
        if (template == null) {
            return null;
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuffer rendered = new StringBuffer();
        Map<String, String> variables = request.getVariables() == null
                ? Map.of() : request.getVariables();
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!variables.containsKey(name)) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "通知链接模板缺少变量：" + name);
            }
            String value = variables.get(name);
            matcher.appendReplacement(rendered,
                    Matcher.quoteReplacement(encode(value == null ? "" : value)));
        }
        matcher.appendTail(rendered);
        if (rendered.indexOf("{") >= 0 || rendered.indexOf("}") >= 0) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "通知链接模板占位符格式不正确");
        }
        return resolveAndValidate(rendered.toString());
    }

    public void validateTemplate(String template) {
        String value = template == null ? "" : template.trim();
        if (value.isEmpty()) {
            return;
        }
        if (value.chars().anyMatch(Character::isISOControl)
                || value.contains("\\") || value.startsWith("//")) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知链接模板不合法");
        }
        Matcher matcher = PLACEHOLDER.matcher(value);
        StringBuffer probe = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(probe, "value");
        }
        matcher.appendTail(probe);
        if (probe.indexOf("{") >= 0 || probe.indexOf("}") >= 0) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "通知链接模板占位符格式不正确");
        }
        try {
            URI uri = URI.create(probe.toString());
            if (uri.isAbsolute()) {
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
                if (!"http".equals(scheme) && !"https".equals(scheme)) {
                    throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                            "通知链接模板仅支持 http/https 地址");
                }
                if (uri.getRawAuthority() == null || uri.getRawAuthority().isBlank()) {
                    throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                            "通知链接模板缺少 host");
                }
            }
        } catch (ApiException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "通知链接模板格式不正确");
        }
    }

    private String resolveAndValidate(String candidate) {
        String value = candidate == null ? "" : candidate.trim();
        if (value.isEmpty() || value.chars().anyMatch(Character::isISOControl)
                || value.contains("\\") || value.startsWith("//")) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知链接地址不合法");
        }
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知链接地址格式不正确");
        }
        if (uri.isAbsolute()) {
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "通知链接仅支持 http/https 地址");
            }
            if (uri.getRawAuthority() == null || uri.getRawAuthority().isBlank()) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知链接缺少 host");
            }
            return value;
        }
        if (publicBaseUrl.isEmpty()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "相对通知链接需要配置 ZENVIS_PUBLIC_BASE_URL");
        }
        try {
            URI resolved = URI.create(publicBaseUrl).resolve(value);
            String scheme = resolved.getScheme() == null ? "" : resolved.getScheme().toLowerCase();
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "通知公共地址仅支持 http/https");
            }
            return resolved.toString();
        } catch (IllegalArgumentException e) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知公共地址格式不正确");
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
