package com.coolxer.service.notification;

import com.coolxer.commons.constant.NotificationConstants;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 通知错误信息脱敏与截断。
 */
@Component
public class NotificationErrorSanitizer {

    public String sanitize(Throwable throwable, List<String> secrets) {
        String message = throwable == null ? null
                : StringUtils.hasText(throwable.getMessage())
                ? throwable.getMessage() : throwable.getClass().getSimpleName();
        if (message == null) {
            message = "通知发送失败";
        }
        if (secrets != null) {
            for (String secret : secrets) {
                if (StringUtils.hasText(secret)) {
                    message = message.replace(secret, "******");
                }
            }
        }
        message = message.replaceAll("(?i)(password|passwd|token|secret|authorization|api[_-]?key)(\\s*[=:]\\s*)[^,\\s;}&]+",
                "$1$2******");
        return message.length() <= NotificationConstants.MAX_ERROR_LENGTH
                ? message : message.substring(0, NotificationConstants.MAX_ERROR_LENGTH);
    }
}
