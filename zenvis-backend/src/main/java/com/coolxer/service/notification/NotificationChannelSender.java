package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;

import java.util.Map;

/**
 * 通知渠道发送 SPI。
 */
public interface NotificationChannelSender {

    NotificationChannelType type();

    void validate(Map<String, Object> config);

    void send(NotificationSource source, Map<String, Object> config, NotificationMessage message);
}
