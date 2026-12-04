package com.coolxer.model.system.dto;

import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.model.system.validation.NotificationLinkRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Map;

/**
 * 通知发送请求。
 */
@Data
public class NotificationSendDto implements NotificationLinkRequest {

    @NotNull(message = "通知源不能为空")
    private Integer sourceId;

    @NotBlank(message = "通知标题不能为空")
    @Size(max = 200, message = "通知标题不能超过200个字符")
    private String title;

    @NotBlank(message = "通知正文不能为空")
    private String content;

    private NotificationSeverity severity = NotificationSeverity.INFO;

    private Map<String, String> variables;

    @Size(max = 2048, message = "通知链接不能超过2048个字符")
    private String link;

    @Size(max = 2048, message = "通知链接模板不能超过2048个字符")
    private String linkTemplate;
}
