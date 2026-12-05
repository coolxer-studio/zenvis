package com.coolxer.dao.mysql.entity;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.constant.MysqlFinalTableName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.util.Date;

/**
 * 工单当前或历史流程任务。
 */
@Data
@Entity
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@Table(
        name = MysqlFinalTableName.T_WORK_ORDER_TASK,
        indexes = @Index(name = "idx_work_order_task_ticket", columnList = "work_order_id,status"))
public class WorkOrderTask extends BaseEntity {

    @Column(name = "work_order_id", nullable = false)
    private Integer workOrderId;

    @Column(name = "node_key", nullable = false, length = 64)
    private String nodeKey;

    @Column(name = "node_name", nullable = false, length = 120)
    private String nodeName;

    @Enumerated(EnumType.STRING)
    @Column(name = "node_type", nullable = false, length = 16)
    private WorkOrderEnums.NodeType nodeType;

    @Column(name = "node_index", nullable = false)
    private Integer nodeIndex;

    @Column(nullable = false)
    private Integer attempt = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WorkOrderEnums.TaskStatus status = WorkOrderEnums.TaskStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "assignee_type", length = 16)
    private WorkOrderEnums.AssigneeType assigneeType;

    @Column(name = "result_schema", columnDefinition = "LONGTEXT")
    private String resultSchema;

    @Column(name = "require_comment")
    private Boolean requireComment = false;

    @Column(name = "result_data", columnDefinition = "LONGTEXT")
    private String resultData;

    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private WorkOrderEnums.Decision decision;

    @Column(length = 4000)
    private String comment;

    @Column(name = "handler_id")
    private Integer handlerId;

    @Column(name = "handler_name", length = 120)
    private String handlerName;

    @Column(name = "handler_email", length = 200)
    private String handlerEmail;

    @Column(name = "activated_at")
    private Date activatedAt;

    @Column(name = "completed_at")
    private Date completedAt;
}
