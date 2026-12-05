package com.coolxer.dao.mysql.entity;

import com.coolxer.dao.mysql.constant.MysqlFinalTableName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

/**
 * 工单幂等键记录。
 */
@Data
@Entity
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@Table(
        name = MysqlFinalTableName.T_WORK_ORDER_IDEMPOTENCY,
        uniqueConstraints = @UniqueConstraint(
                name = "uk_work_order_idempotency",
                columnNames = {"scope", "idempotency_key"}),
        indexes = @Index(name = "idx_work_order_idempotency_ticket", columnList = "work_order_id"))
public class WorkOrderIdempotency extends BaseEntity {

    @Column(nullable = false, length = 32)
    private String scope;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "work_order_id", nullable = false)
    private Integer workOrderId;
}
