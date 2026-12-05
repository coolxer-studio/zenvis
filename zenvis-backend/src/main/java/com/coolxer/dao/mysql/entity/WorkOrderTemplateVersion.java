package com.coolxer.dao.mysql.entity;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.constant.MysqlFinalTableName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.util.Date;

/**
 * 工单模板版本配置。
 */
@Data
@Entity
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@Table(
        name = MysqlFinalTableName.T_WORK_ORDER_TEMPLATE_VERSION,
        uniqueConstraints = @UniqueConstraint(
                name = "uk_work_order_template_version",
                columnNames = {"template_id", "version"}),
        indexes = @Index(
                name = "idx_work_order_template_version_status",
                columnList = "template_id,status"))
public class WorkOrderTemplateVersion extends BaseEntity {

    @Column(name = "template_id", nullable = false)
    private Integer templateId;

    @Column(nullable = false)
    private Integer version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WorkOrderEnums.VersionStatus status = WorkOrderEnums.VersionStatus.DRAFT;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 64)
    private String category;

    @Column(length = 1000)
    private String description;

    @Column(name = "priority_options", columnDefinition = "LONGTEXT")
    private String priorityOptions;

    @Column(name = "default_priority", length = 16)
    private String defaultPriority = "MEDIUM";

    @Column(name = "sla_hours")
    private Integer slaHours = 0;

    @Column(name = "form_schema", columnDefinition = "LONGTEXT")
    private String formSchema;

    @Column(name = "workflow_nodes", columnDefinition = "LONGTEXT")
    private String workflowNodes;

    @Column(name = "notification_events", columnDefinition = "LONGTEXT")
    private String notificationEvents;

    @Column(name = "visible_user_ids", columnDefinition = "LONGTEXT")
    private String visibleUserIds;

    @Column(name = "default_observer_user_ids", columnDefinition = "LONGTEXT")
    private String defaultObserverUserIds;

    @Enumerated(EnumType.STRING)
    @Column(name = "compat_source", length = 16)
    private WorkOrderEnums.CompatSource compatSource;

    @Column(name = "published_at")
    private Date publishedAt;

    @Column(name = "published_by")
    private Integer publishedBy;
}
