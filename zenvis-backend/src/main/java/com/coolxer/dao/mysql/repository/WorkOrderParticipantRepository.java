package com.coolxer.dao.mysql.repository;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.WorkOrderParticipant;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WorkOrderParticipantRepository
        extends BaseRepository<WorkOrderParticipant, Integer> {

    List<WorkOrderParticipant> findByWorkOrderIdOrderByIdAsc(Integer workOrderId);

    List<WorkOrderParticipant> findByTaskIdAndRoleAndActiveTrue(
            Integer taskId, WorkOrderEnums.ParticipantRole role);

    List<WorkOrderParticipant> findByTaskIdInAndRoleAndActiveTrue(
            Collection<Integer> taskIds, WorkOrderEnums.ParticipantRole role);

    List<WorkOrderParticipant> findByTaskIdAndRoleOrderByIdAsc(
            Integer taskId, WorkOrderEnums.ParticipantRole role);

    Optional<WorkOrderParticipant> findFirstByWorkOrderIdAndUserId(
            Integer workOrderId, Integer userId);

    boolean existsByWorkOrderIdAndUserId(Integer workOrderId, Integer userId);
}
