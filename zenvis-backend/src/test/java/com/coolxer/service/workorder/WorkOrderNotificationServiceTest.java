package com.coolxer.service.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderTask;
import com.coolxer.dao.mysql.repository.WorkOrderParticipantRepository;
import com.coolxer.model.system.dto.NotificationSendDto;
import com.coolxer.service.notification.NotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkOrderNotificationServiceTest {

    @AfterEach
    void cleanup() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void rendersConfiguredEventAndSendsAfterCommit() {
        NotificationService notificationService = mock(NotificationService.class);
        WorkOrderNotificationService service = new WorkOrderNotificationService(
                notificationService, mock(WorkOrderParticipantRepository.class));
        ReflectionTestUtils.setField(service, "publicBaseUrl", "https://zenvis.example.com");

        TransactionSynchronizationManager.initSynchronization();
        service.notifyEvent(ticket(true), task(), WorkOrderEnums.EventType.SUBMITTED,
                user(2, "张三"), "提交说明");

        verify(notificationService, never()).send(any());
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);

        ArgumentCaptor<NotificationSendDto> captor =
                ArgumentCaptor.forClass(NotificationSendDto.class);
        verify(notificationService).send(captor.capture());
        NotificationSendDto dto = captor.getValue();
        assertThat(dto.getSourceId()).isEqualTo(5);
        assertThat(dto.getTitle()).isEqualTo("工单标题");
        assertThat(dto.getContent()).isEqualTo("WO-1 当前待审批，节点：审批");
        assertThat(dto.getLinkTemplate())
                .isEqualTo("/#/service/low-code-page/work-order-detail?ticket_id={ticket_id}");
        assertThat(dto.getVariables())
                .containsEntry("ticket_id", "1")
                .containsEntry("detail_url",
                        "https://zenvis.example.com/#/service/low-code-page/work-order-detail?ticket_id=1");
    }

    @Test
    void ignoresDisabledOrUnknownEvents() {
        NotificationService notificationService = mock(NotificationService.class);
        WorkOrderNotificationService service = new WorkOrderNotificationService(
                notificationService, mock(WorkOrderParticipantRepository.class));

        service.notifyEvent(ticket(false), task(), WorkOrderEnums.EventType.SUBMITTED,
                user(2, "张三"), null);
        service.notifyEvent(ticket(true), task(), WorkOrderEnums.EventType.COMPLETED,
                user(2, "张三"), null);

        verify(notificationService, never()).send(any());
    }

    @Test
    void notificationFailureDoesNotBreakWorkOrderFlow() {
        NotificationService notificationService = mock(NotificationService.class);
        when(notificationService.send(any())).thenThrow(new IllegalStateException("smtp down"));
        WorkOrderNotificationService service = new WorkOrderNotificationService(
                notificationService, mock(WorkOrderParticipantRepository.class));

        assertThatCode(() -> service.notifyEvent(ticket(true), task(),
                WorkOrderEnums.EventType.SUBMITTED,
                user(2, "张三"), null))
                .doesNotThrowAnyException();
    }

    private WorkOrder ticket(boolean enabled) {
        String events = """
                [{"eventType":"SUBMITTED","enabled":%s,"sourceId":5,
                  "titleTemplate":"{title}",
                  "contentTemplate":"{ticket_no} 当前{status_label}，节点：{node_name}",
                  "linkTemplate":"/#/service/low-code-page/work-order-detail?ticket_id={ticket_id}"}]
                """.formatted(enabled);
        WorkOrder ticket = new WorkOrder();
        ticket.setId(1);
        ticket.setCode("WO-1");
        ticket.setTitle("工单标题");
        ticket.setTemplateName("模板");
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        ticket.setCurrentNodeType(WorkOrderEnums.NodeType.APPROVAL);
        ticket.setCurrentNodeName("审批");
        ticket.setPriority("HIGH");
        ticket.setApplicantName("李四");
        ticket.setTemplateSnapshot("{\"notificationEvents\":" + events + "}");
        return ticket;
    }

    private WorkOrderTask task() {
        WorkOrderTask task = new WorkOrderTask();
        task.setId(10);
        task.setNodeName("审批");
        task.setNodeType(WorkOrderEnums.NodeType.APPROVAL);
        return task;
    }

    private User user(int id, String name) {
        User user = new User();
        user.setId(id);
        user.setName(name);
        return user;
    }
}
