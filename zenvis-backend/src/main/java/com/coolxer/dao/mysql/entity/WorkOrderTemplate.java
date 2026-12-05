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

/**
 * 工单模板主体，具体可发布配置保存在版本表中。
 */
@Data
@Entity
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@Table(
        name = MysqlFinalTableName.T_WORK_ORDER_TEMPLATE,
        uniqueConstraints = @UniqueConstraint(name = "uk_work_order_template_code", columnNames = "code"),
        indexes = @Index(name = "idx_work_order_template_status", columnList = "status,is_delete"))
public class WorkOrderTemplate extends BaseEntity {

    @Column(nullable = false, length = 64)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 64)
    private String category;

    @Column(length = 1000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WorkOrderEnums.TemplateStatus status = WorkOrderEnums.TemplateStatus.ENABLED;

    @Column(name = "published_version_id")
    private Integer publishedVersionId;

    @Column(name = "draft_version_id")
    private Integer draftVersionId;
}
