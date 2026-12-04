package com.coolxer.model.system.dto;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.model.base.dto.PageDto;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 通知消息检索条件。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class NotificationMessageSearchDto extends PageDto {

    private String keyword;

    private NotificationMessageStatus status;

    private NotificationChannelType channelType;

    private Integer sourceId;

    private Boolean isTest;

    private String startTime;

    private String endTime;

    @JsonIgnore
    public void setChannel_type(NotificationChannelType channelType) {
        this.channelType = channelType;
    }

    @JsonIgnore
    public void setSource_id(Integer sourceId) {
        this.sourceId = sourceId;
    }

    @JsonIgnore
    public void setIs_test(Boolean isTest) {
        this.isTest = isTest;
    }

    @JsonIgnore
    public void setStart_time(String startTime) {
        this.startTime = startTime;
    }

    @JsonIgnore
    public void setEnd_time(String endTime) {
        this.endTime = endTime;
    }
}
