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
 * 工单参与人，用于服务端可见性和我的工单查询。
 */
@Data
@Entity
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@Table(
        name = MysqlFinalTableName.T_WORK_ORDER_PARTICIPANT,
        indexes = {
                @Index(name = "idx_work_order_participant_user", columnList = "work_order_id,user_id"),
                @Index(name = "idx_work_order_participant_task", columnList = "task_id,role,active"),
                @Index(name = "idx_work_order_participant_lookup", columnList = "user_id,role,active")
        })
public class WorkOrderParticipant extends BaseEntity {

    @Column(name = "work_order_id", nullable = false)
    private Integer workOrderId;

    @Column(name = "task_id")
    private Integer taskId;

    @Column(name = "user_id", nullable = false)
    private Integer userId;

    @Column(name = "user_name", length = 120)
    private String userName;

    @Column(name = "user_email", length = 200)
    private String userEmail;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WorkOrderEnums.ParticipantRole role;

    @Column(nullable = false)
    private Boolean active = true;
}
