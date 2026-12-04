package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 通知渠道适配器路由。
 */
@Service
public class NotificationChannelService {

    private final Map<NotificationChannelType, NotificationChannelSender> senders =
            new EnumMap<>(NotificationChannelType.class);

    public NotificationChannelService(List<NotificationChannelSender> senderList) {
        for (NotificationChannelSender sender : senderList) {
            NotificationChannelSender existing = senders.put(sender.type(), sender);
            if (existing != null) {
                throw new IllegalStateException("重复的通知渠道发送器：" + sender.type());
            }
        }
    }

    public void validate(NotificationChannelType type, Map<String, Object> config) {
        sender(type).validate(config);
    }

    public void send(NotificationSource source,
                     Map<String, Object> config,
                     NotificationMessage message) {
        sender(source.getType()).send(source, config, message);
    }

    private NotificationChannelSender sender(NotificationChannelType type) {
        NotificationChannelSender sender = type == null ? null : senders.get(type);
        if (sender == null) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "不支持的通知渠道类型");
        }
        return sender;
    }
}
