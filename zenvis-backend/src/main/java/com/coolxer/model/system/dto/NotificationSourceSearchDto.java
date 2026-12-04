package com.coolxer.model.system.dto;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.model.base.dto.PageDto;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 通知源检索条件。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class NotificationSourceSearchDto extends PageDto {

    private String name;

    private NotificationChannelType type;

    private Boolean enabled;
}
