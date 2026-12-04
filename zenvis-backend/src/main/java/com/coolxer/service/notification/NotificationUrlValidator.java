package com.coolxer.service.notification;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;

/**
 * 通知 Webhook 地址安全校验，避免将管理员配置变成任意内网请求入口。
 */
@Component
public class NotificationUrlValidator {

    private final boolean allowPrivateUrls;

    public NotificationUrlValidator(
            @Value("${app.notification.allow-private-webhook-urls:false}") boolean allowPrivateUrls) {
        this.allowPrivateUrls = allowPrivateUrls;
    }

    public void validate(String rawUrl) {
        String value = rawUrl == null ? "" : rawUrl.trim();
        if (value.isEmpty() || value.chars().anyMatch(Character::isISOControl)
                || value.contains("\\") || value.startsWith("//")) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知 Webhook 地址不合法");
        }
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "通知 Webhook 地址仅支持 http/https");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "通知 Webhook 地址缺少 host");
            }
            if (uri.getUserInfo() != null) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "通知 Webhook 地址不能包含用户名或密码");
            }
            if (!allowPrivateUrls && isPrivateOrLocalHost(uri.getHost())) {
                throw new ApiException(ResultCodeEnum.NO_AUTHORITY.getCode(),
                        "通知 Webhook 地址不允许指向本机或内网地址");
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知 Webhook 地址格式不正确");
        }
    }

    private boolean isPrivateOrLocalHost(String host) throws Exception {
        for (InetAddress address : InetAddress.getAllByName(host)) {
            if (address.isAnyLocalAddress()
                    || address.isLoopbackAddress()
                    || address.isLinkLocalAddress()
                    || address.isSiteLocalAddress()
                    || address.isMulticastAddress()
                    || isUniqueLocalIpv6(address)) {
                return true;
            }
        }
        return false;
    }

    private boolean isUniqueLocalIpv6(InetAddress address) {
        if (!(address instanceof Inet6Address)) {
            return false;
        }
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
    }
}
