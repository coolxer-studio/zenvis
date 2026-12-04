package com.coolxer.commons.enums;

import lombok.Getter;

/**
 * 通知渠道类型。
 */
@Getter
public enum NotificationChannelType {

    EMAIL("邮件"),
    WECOM("企业微信"),
    FEISHU("飞书"),
    WEBHOOK("通用 Webhook");

    private final String description;

    NotificationChannelType(String description) {
        this.description = description;
    }
}
