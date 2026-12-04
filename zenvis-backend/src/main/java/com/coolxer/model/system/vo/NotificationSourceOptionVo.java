package com.coolxer.model.system.vo;

import com.coolxer.commons.enums.NotificationChannelType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通知源下拉选项。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NotificationSourceOptionVo {

    private Integer value;
    private String label;
    private NotificationChannelType type;
}
