package com.coolxer.dao.mysql.repository;

import com.coolxer.dao.mysql.entity.WorkOrderAttachment;

import java.util.List;

public interface WorkOrderAttachmentRepository
        extends BaseRepository<WorkOrderAttachment, Integer> {

    List<WorkOrderAttachment> findByWorkOrderIdAndIsDeleteOrderByCreateTimeAsc(
            Integer workOrderId, Integer isDelete);

    List<WorkOrderAttachment> findByIdIn(List<Integer> ids);

    long countByWorkOrderIdAndIsDelete(Integer workOrderId, Integer isDelete);
}
