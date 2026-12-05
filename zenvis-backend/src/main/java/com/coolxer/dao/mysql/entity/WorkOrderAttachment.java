package com.coolxer.dao.mysql.entity;

import com.coolxer.dao.mysql.constant.MysqlFinalTableName;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

/**
 * 工单附件元数据。
 */
@Data
@Entity
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@Table(
        name = MysqlFinalTableName.T_WORK_ORDER_ATTACHMENT,
        indexes = @Index(name = "idx_work_order_attachment_ticket", columnList = "work_order_id,is_delete"))
public class WorkOrderAttachment extends BaseEntity {

    @Column(name = "work_order_id", nullable = false)
    private Integer workOrderId;

    @Column(name = "action_id")
    private Integer actionId;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "object_name", nullable = false, length = 500)
    private String objectName;

    @Column(length = 120)
    private String bucket;

    @Column(name = "content_type", length = 120)
    private String contentType;

    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    @Column(name = "uploader_id", nullable = false)
    private Integer uploaderId;

    @Column(name = "uploader_name", length = 120)
    private String uploaderName;
}
