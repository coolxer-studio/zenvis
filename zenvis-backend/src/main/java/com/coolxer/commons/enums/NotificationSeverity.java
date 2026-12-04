package com.coolxer.commons.enums;

import lombok.Getter;

/**
 * 通知消息级别。
 */
@Getter
public enum NotificationSeverity {

    INFO("信息"),
    WARNING("警告"),
    ERROR("错误");

    private final String description;

    NotificationSeverity(String description) {
        this.description = description;
    }
}
