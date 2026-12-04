package com.coolxer.dao.mysql.entity;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.dao.mysql.constant.MysqlFinalTableName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 通知源。
 */
@Data
@Entity
@Accessors(chain = true)
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Table(name = MysqlFinalTableName.T_SYS_NOTIFICATION_SOURCE,
        uniqueConstraints = @UniqueConstraint(
                name = "uk_notification_source_name",
                columnNames = {"name"}
        ))
public class NotificationSource extends BaseEntity {

    /**
     * 通知源名称。
     */
    @Column(nullable = false, length = 100)
    private String name;

    /**
     * 渠道类型。
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private NotificationChannelType type;

    /**
     * 渠道配置的 AES-GCM 密文。
     */
    @Column(name = "config_ciphertext", nullable = false, columnDefinition = "LONGTEXT")
    private String configCiphertext;

    /**
     * 默认通知链接模板。
     */
    @Column(name = "link_template", length = 2048)
    private String linkTemplate;

    /**
     * 是否启用。
     */
    @Column(nullable = false)
    private Boolean enabled = true;

    /**
     * 备注。
     */
    @Column(length = 500)
    private String remark;
}
