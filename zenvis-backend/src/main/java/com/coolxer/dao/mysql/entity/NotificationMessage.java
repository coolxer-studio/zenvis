package com.coolxer.dao.mysql.entity;

import com.coolxer.commons.constant.NotificationConstants;
import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.dao.mysql.constant.MysqlFinalTableName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Date;

/**
 * 通知消息发送记录。
 */
@Data
@Entity
@Accessors(chain = true)
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Table(name = MysqlFinalTableName.T_SYS_NOTIFICATION_MESSAGE,
        indexes = {
                @Index(name = "idx_notification_message_due",
                        columnList = "status,next_retry_at"),
                @Index(name = "idx_notification_message_created",
                        columnList = "create_time")
        })
public class NotificationMessage extends BaseEntity {

    @Column(name = "source_id")
    private Integer sourceId;

    @Column(name = "source_name", nullable = false, length = 100)
    private String sourceName;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel_type", nullable = false, length = 32)
    private NotificationChannelType channelType;

    @Column(name = "target_summary", length = 500)
    private String targetSummary;

    @Column(nullable = false, length = NotificationConstants.MAX_TITLE_LENGTH)
    private String title;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String content;

    @Column(name = "content_format", nullable = false, length = 32)
    private String contentFormat = NotificationConstants.CONTENT_FORMAT_MARKDOWN;

    /**
     * 发送时传入的模板变量，供通用 Webhook 和重发使用。
     */
    @Column(name = "request_variables", columnDefinition = "LONGTEXT")
    private String requestVariables;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private NotificationSeverity severity = NotificationSeverity.INFO;

    @Column(length = NotificationConstants.MAX_LINK_LENGTH)
    private String link;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private NotificationMessageStatus status = NotificationMessageStatus.PENDING;

    @Column(name = "attempt_count", nullable = false)
    private Integer attemptCount = 0;

    @Column(name = "max_attempts", nullable = false)
    private Integer maxAttempts = NotificationConstants.DEFAULT_MAX_ATTEMPTS;

    @Column(name = "next_retry_at")
    private Date nextRetryAt;

    @Column(name = "last_attempt_at")
    private Date lastAttemptAt;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "is_test", nullable = false)
    private Boolean isTest = false;

    @Column(name = "retry_of_id")
    private Integer retryOfId;

    @Column(name = "sent_at")
    private Date sentAt;

    @Column(name = "finished_at")
    private Date finishedAt;
}
