package com.coolxer.model.system.dto;

import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.model.system.validation.NotificationLinkRequest;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Map;

/**
 * 通知源测试发送请求。
 */
@Data
public class NotificationTestSendDto implements NotificationLinkRequest {

    @Size(max = 200, message = "通知标题不能超过200个字符")
    private String title;

    private String content;

    private NotificationSeverity severity = NotificationSeverity.INFO;

    private Map<String, String> variables;

    @Size(max = 2048, message = "通知链接不能超过2048个字符")
    private String link;

    @Size(max = 2048, message = "通知链接模板不能超过2048个字符")
    private String linkTemplate;
}
