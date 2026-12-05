package com.coolxer.dao.mysql.repository;

import com.coolxer.dao.mysql.entity.WorkOrderAction;

import java.util.List;

public interface WorkOrderActionRepository extends BaseRepository<WorkOrderAction, Integer> {

    List<WorkOrderAction> findByWorkOrderIdOrderByCreateTimeAscIdAsc(Integer workOrderId);
}
