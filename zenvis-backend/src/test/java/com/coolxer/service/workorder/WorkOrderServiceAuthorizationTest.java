package com.coolxer.service.workorder;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.repository.WorkOrderRepository;
import com.coolxer.model.workorder.WorkOrderRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkOrderServiceAuthorizationTest {

    private WorkOrderRepository workOrderRepository;
    private WorkOrderAccessService accessService;
    private WorkOrderService service;
    private User user;
    private WorkOrder ticket;

    @BeforeEach
    void setUp() {
        workOrderRepository = mock(WorkOrderRepository.class);
        accessService = mock(WorkOrderAccessService.class);
        service = new WorkOrderService(workOrderRepository, null, null, null, null,
                null, null, null, null, accessService, null, null, null);

        user = new User();
        user.setId(7);
        ticket = new WorkOrder();
        ticket.setId(5);
        ticket.setApplicantId(99);
        when(workOrderRepository.findById(5)).thenReturn(Optional.of(ticket));
        doThrow(new ApiException(ResultCodeEnum.NO_AUTHORITY))
                .when(accessService).requireView(ticket, user);
    }

    @Test
    void updateRequiresViewBeforeEditing() {
        assertThatThrownBy(() -> service.update(user, 5, new WorkOrderRequest.Create()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("没有权限");
        verify(accessService).requireView(ticket, user);
    }

    @Test
    void actionRequiresViewBeforeHandling() {
        assertThatThrownBy(() -> service.action(user, 5, new WorkOrderRequest.Action()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("没有权限");
        verify(accessService).requireView(ticket, user);
    }

    @Test
    void cancelRequiresViewBeforeCancelling() {
        assertThatThrownBy(() -> service.cancel(user, 5, new WorkOrderRequest.Cancel()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("没有权限");
        verify(accessService).requireView(ticket, user);
    }

    @Test
    void cancelRequiresApplicantOrSuperAdmin() {
        WorkOrder otherTicket = new WorkOrder();
        otherTicket.setId(6);
        otherTicket.setApplicantId(99);
        User viewer = new User();
        viewer.setId(8);
        when(workOrderRepository.findById(6)).thenReturn(Optional.of(otherTicket));
        doThrow(new ApiException(ResultCodeEnum.NO_AUTHORITY))
                .when(accessService).requireCancel(otherTicket, viewer);

        assertThatThrownBy(() -> service.cancel(viewer, 6, new WorkOrderRequest.Cancel()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("没有权限");
        verify(accessService).requireCancel(otherTicket, viewer);
    }

    @Test
    void cancelActionChecksPermissionBeforeTerminalStatus() {
        WorkOrder terminal = new WorkOrder();
        terminal.setId(7);
        terminal.setApplicantId(99);
        terminal.setStatus(WorkOrderEnums.Status.COMPLETED);
        User viewer = new User();
        viewer.setId(8);
        when(workOrderRepository.findById(7)).thenReturn(Optional.of(terminal));
        doThrow(new ApiException(ResultCodeEnum.NO_AUTHORITY))
                .when(accessService).requireCancel(terminal, viewer);

        WorkOrderRequest.Action request = new WorkOrderRequest.Action();
        request.setAction(WorkOrderEnums.ActionType.CANCEL);
        request.setExpectedVersion(1L);

        assertThatThrownBy(() -> service.action(viewer, 7, request))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("没有权限");
        verify(accessService).requireCancel(terminal, viewer);
    }

    @Test
    void draftSchemaRequiresApplicantOrManagePermission() {
        WorkOrder draft = new WorkOrder();
        draft.setId(10);
        draft.setApplicantId(99);
        draft.setStatus(WorkOrderEnums.Status.DRAFT);
        User viewer = new User();
        viewer.setId(8);
        when(workOrderRepository.findById(10)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> service.editFormSchema(viewer, 10))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("没有权限");
    }
}
