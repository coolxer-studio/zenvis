package com.coolxer.dao.mysql.repository;

import com.coolxer.dao.mysql.entity.WorkOrderTask;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WorkOrderTaskRepository extends BaseRepository<WorkOrderTask, Integer> {

    List<WorkOrderTask> findByWorkOrderIdOrderByNodeIndexAscAttemptAsc(Integer workOrderId);

    List<WorkOrderTask> findByIdIn(Collection<Integer> ids);

    Optional<WorkOrderTask> findFirstByWorkOrderIdAndStatusOrderByIdDesc(
            Integer workOrderId, com.coolxer.commons.enums.WorkOrderEnums.TaskStatus status);
}
