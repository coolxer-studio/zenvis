package com.coolxer.model.system.vo;

import com.coolxer.commons.enums.NotificationChannelType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通知渠道类型下拉选项。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NotificationChannelTypeOptionVo {

    private String value;
    private String label;

    public static NotificationChannelTypeOptionVo from(NotificationChannelType type) {
        return new NotificationChannelTypeOptionVo(type.name(), type.getDescription());
    }
}
