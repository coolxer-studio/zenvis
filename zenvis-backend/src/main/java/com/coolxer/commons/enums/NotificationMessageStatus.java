package com.coolxer.commons.enums;

import lombok.Getter;

/**
 * 通知消息发送状态。
 */
@Getter
public enum NotificationMessageStatus {

    PENDING("待发送"),
    SENDING("发送中"),
    RETRY_WAIT("等待重试"),
    SUCCESS("发送成功"),
    FAILED("发送失败");

    private final String description;

    NotificationMessageStatus(String description) {
        this.description = description;
    }
}
