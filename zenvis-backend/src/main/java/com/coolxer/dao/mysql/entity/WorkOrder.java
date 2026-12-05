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
import jakarta.persistence.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.util.Date;

/**
 * 工单实例。
 */
@Data
@Entity
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@Table(
        name = MysqlFinalTableName.T_WORK_ORDER,
        uniqueConstraints = @UniqueConstraint(name = "uk_work_order_code", columnNames = "code"),
        indexes = {
                @Index(name = "idx_work_order_applicant", columnList = "applicant_id,status"),
                @Index(name = "idx_work_order_template", columnList = "template_id"),
                @Index(name = "idx_work_order_due", columnList = "due_at,status")
        })
public class WorkOrder extends BaseEntity {

    @Column(nullable = false, length = 40)
    private String code;

    @Column(name = "template_id", nullable = false)
    private Integer templateId;

    @Column(name = "template_version_id", nullable = false)
    private Integer templateVersionId;

    @Column(name = "template_code", nullable = false, length = 64)
    private String templateCode;

    @Column(name = "template_name", nullable = false, length = 120)
    private String templateName;

    @Column(name = "template_snapshot", columnDefinition = "LONGTEXT")
    private String templateSnapshot;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 16)
    private String priority = "MEDIUM";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WorkOrderEnums.Status status = WorkOrderEnums.Status.DRAFT;

    @Column(name = "current_task_id")
    private Integer currentTaskId;

    @Column(name = "current_node_key", length = 64)
    private String currentNodeKey;

    @Column(name = "current_node_name", length = 120)
    private String currentNodeName;

    @Enumerated(EnumType.STRING)
    @Column(name = "current_node_type", length = 16)
    private WorkOrderEnums.NodeType currentNodeType;

    @Column(name = "applicant_id", nullable = false)
    private Integer applicantId;

    @Column(name = "applicant_name", length = 120)
    private String applicantName;

    @Column(name = "applicant_email", length = 200)
    private String applicantEmail;

    @Column(length = 200)
    private String source;

    @Column(name = "external_ref", length = 200)
    private String externalRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WorkOrderEnums.Origin origin = WorkOrderEnums.Origin.WEB;

    @Enumerated(EnumType.STRING)
    @Column(name = "compat_source", length = 16)
    private WorkOrderEnums.CompatSource compatSource;

    @Column(name = "form_data", columnDefinition = "LONGTEXT")
    private String formData;

    @Column(name = "assignee_selections", columnDefinition = "LONGTEXT")
    private String assigneeSelections;

    @Column(name = "due_at")
    private Date dueAt;

    @Column(name = "submitted_at")
    private Date submittedAt;

    @Column(name = "completed_at")
    private Date completedAt;

    @Column(name = "cancelled_at")
    private Date cancelledAt;

    @Version
    @Column(name = "lock_version", nullable = false, columnDefinition = "BIGINT DEFAULT 0")
    private Long lockVersion = 0L;
}
