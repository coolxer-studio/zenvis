package com.coolxer.service.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderParticipant;
import com.coolxer.dao.mysql.entity.WorkOrderTask;
import com.coolxer.dao.mysql.repository.WorkOrderParticipantRepository;
import com.coolxer.dao.mysql.repository.WorkOrderRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTaskRepository;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkOrderServiceListTest {

    @Test
    void listFlagsCancelOnlyForApplicant() {
        WorkOrderRepository workOrderRepository = mock(WorkOrderRepository.class);
        WorkOrderTaskRepository taskRepository = mock(WorkOrderTaskRepository.class);
        WorkOrderParticipantRepository participantRepository =
                mock(WorkOrderParticipantRepository.class);
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        WorkOrderService service = new WorkOrderService(workOrderRepository, taskRepository,
                participantRepository, null, null, null, null, null, null,
                accessService, null, null, null);

        User user = new User();
        user.setId(7);
        WorkOrder own = new WorkOrder();
        own.setId(1);
        own.setApplicantId(7);
        own.setStatus(WorkOrderEnums.Status.PENDING);
        WorkOrder other = new WorkOrder();
        other.setId(2);
        other.setApplicantId(99);
        other.setStatus(WorkOrderEnums.Status.PENDING);
        other.setCurrentTaskId(10);
        WorkOrderTask currentTask = new WorkOrderTask();
        currentTask.setId(10);

        when(workOrderRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(own, other)));
        when(accessService.isSuperAdmin(user)).thenReturn(false);
        when(accessService.canManage(user)).thenReturn(false);
        when(accessService.canCancel(own, user, false)).thenReturn(true);
        when(accessService.canCancel(other, user, false)).thenReturn(false);
        when(taskRepository.findByIdIn(anyList())).thenReturn(List.of(currentTask));
        when(participantRepository.findByTaskIdInAndRoleAndActiveTrue(
                anyList(), eq(WorkOrderEnums.ParticipantRole.ASSIGNEE)))
                .thenReturn(List.of(new WorkOrderParticipant()
                        .setTaskId(10)
                        .setUserId(99)
                        .setRole(WorkOrderEnums.ParticipantRole.ASSIGNEE)
                        .setActive(true)));

        PageRowsVo<WorkOrderViews.ListItem> rows = service.list(user, new WorkOrderRequest.Search());

        assertThat(rows.getRows().get(0).isCanCancel()).isTrue();
        assertThat(rows.getRows().get(0).isCanTransfer()).isFalse();
        assertThat(rows.getRows().get(1).isCanCancel()).isFalse();
        assertThat(rows.getRows().get(1).isCanTransfer()).isFalse();
    }

    @Test
    void listFlagsTransferForManageMenuUser() {
        WorkOrderRepository workOrderRepository = mock(WorkOrderRepository.class);
        WorkOrderTaskRepository taskRepository = mock(WorkOrderTaskRepository.class);
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        WorkOrderService service = new WorkOrderService(workOrderRepository, taskRepository,
                null, null, null, null, null, null, null,
                accessService, null, null, null);

        User user = new User();
        user.setId(7);
        WorkOrder ticket = new WorkOrder();
        ticket.setId(2);
        ticket.setApplicantId(99);
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        ticket.setCurrentTaskId(10);
        WorkOrderTask currentTask = new WorkOrderTask();
        currentTask.setId(10);

        when(workOrderRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ticket)));
        when(accessService.isSuperAdmin(user)).thenReturn(false);
        when(accessService.canManage(user)).thenReturn(true);
        when(accessService.canCancel(ticket, user, false)).thenReturn(false);
        when(taskRepository.findByIdIn(anyList())).thenReturn(List.of(currentTask));

        PageRowsVo<WorkOrderViews.ListItem> rows = service.list(user, new WorkOrderRequest.Search());

        assertThat(rows.getRows().get(0).isCanCancel()).isFalse();
        assertThat(rows.getRows().get(0).isCanTransfer()).isTrue();
    }
}
