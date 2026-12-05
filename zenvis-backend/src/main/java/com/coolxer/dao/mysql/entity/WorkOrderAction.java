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

/**
 * 工单不可变动作时间线。
 */
@Data
@Entity
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@Table(
        name = MysqlFinalTableName.T_WORK_ORDER_ACTION,
        indexes = @Index(name = "idx_work_order_action_ticket", columnList = "work_order_id,create_time"))
public class WorkOrderAction extends BaseEntity {

    @Column(name = "work_order_id", nullable = false)
    private Integer workOrderId;

    @Column(name = "task_id")
    private Integer taskId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 24)
    private WorkOrderEnums.ActionType actionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 16)
    private WorkOrderEnums.Status fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 16)
    private WorkOrderEnums.Status toStatus;

    @Column(name = "operator_id")
    private Integer operatorId;

    @Column(name = "operator_name", length = 120)
    private String operatorName;

    @Column(name = "operator_email", length = 200)
    private String operatorEmail;

    @Column(length = 4000)
    private String comment;

    @Column(name = "result_data", columnDefinition = "LONGTEXT")
    private String resultData;

    @Column(name = "transfer_user_ids", columnDefinition = "LONGTEXT")
    private String transferUserIds;
}
