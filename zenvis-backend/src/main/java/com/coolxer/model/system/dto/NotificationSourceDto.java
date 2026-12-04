package com.coolxer.model.system.dto;

import com.coolxer.commons.enums.NotificationChannelType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Map;

/**
 * 通知源创建/更新请求。
 */
@Data
public class NotificationSourceDto {

    @NotBlank(message = "通知源名称不能为空")
    @Size(max = 100, message = "通知源名称不能超过100个字符")
    private String name;

    @NotNull(message = "通知渠道类型不能为空")
    private NotificationChannelType type;

    private Map<String, Object> config;

    @Size(max = 2048, message = "通知链接模板不能超过2048个字符")
    private String linkTemplate;

    private Boolean enabled = true;

    @Size(max = 500, message = "备注不能超过500个字符")
    private String remark;
}
