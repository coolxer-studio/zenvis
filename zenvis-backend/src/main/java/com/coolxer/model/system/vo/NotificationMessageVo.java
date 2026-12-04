package com.coolxer.model.system.vo;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import lombok.Data;

import java.util.Date;

/**
 * 通知消息展示对象。
 */
@Data
public class NotificationMessageVo {

    private Integer id;
    private Integer sourceId;
    private String sourceName;
    private NotificationChannelType channelType;
    private String channelTypeDescription;
    private String targetSummary;
    private String title;
    private String content;
    private String contentFormat;
    private NotificationSeverity severity;
    private String severityDescription;
    private String link;
    private NotificationMessageStatus status;
    private String statusDescription;
    private Integer attemptCount;
    private Integer maxAttempts;
    private Date nextRetryAt;
    private Date lastAttemptAt;
    private String lastError;
    private Boolean isTest;
    private Integer retryOfId;
    private Date sentAt;
    private Date finishedAt;
    private Date createTime;
    private Date updateTime;

    public static NotificationMessageVo from(NotificationMessage message) {
        NotificationMessageVo vo = new NotificationMessageVo();
        vo.setId(message.getId());
        vo.setSourceId(message.getSourceId());
        vo.setSourceName(message.getSourceName());
        vo.setChannelType(message.getChannelType());
        vo.setChannelTypeDescription(message.getChannelType() == null
                ? "" : message.getChannelType().getDescription());
        vo.setTargetSummary(message.getTargetSummary());
        vo.setTitle(message.getTitle());
        vo.setContent(message.getContent());
        vo.setContentFormat(message.getContentFormat());
        vo.setSeverity(message.getSeverity());
        vo.setSeverityDescription(message.getSeverity() == null
                ? "" : message.getSeverity().getDescription());
        vo.setLink(message.getLink());
        vo.setStatus(message.getStatus());
        vo.setStatusDescription(message.getStatus() == null
                ? "" : message.getStatus().getDescription());
        vo.setAttemptCount(message.getAttemptCount());
        vo.setMaxAttempts(message.getMaxAttempts());
        vo.setNextRetryAt(message.getNextRetryAt());
        vo.setLastAttemptAt(message.getLastAttemptAt());
        vo.setLastError(message.getLastError());
        vo.setIsTest(Boolean.TRUE.equals(message.getIsTest()));
        vo.setRetryOfId(message.getRetryOfId());
        vo.setSentAt(message.getSentAt());
        vo.setFinishedAt(message.getFinishedAt());
        vo.setCreateTime(message.getCreateTime());
        vo.setUpdateTime(message.getUpdateTime());
        return vo;
    }
}
