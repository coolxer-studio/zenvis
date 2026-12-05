package com.coolxer.service.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderTask;
import com.coolxer.dao.mysql.repository.WorkOrderParticipantRepository;
import com.coolxer.model.system.dto.NotificationSendDto;
import com.coolxer.service.notification.NotificationService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工单事件通知。通知失败不阻断工单流转。
 */
@Slf4j
@Service
public class WorkOrderNotificationService {

    private final NotificationService notificationService;
    private final WorkOrderParticipantRepository participantRepository;

    @Value("${app.notification.public-base-url:}")
    private String publicBaseUrl;

    public WorkOrderNotificationService(NotificationService notificationService,
                                        WorkOrderParticipantRepository participantRepository) {
        this.notificationService = notificationService;
        this.participantRepository = participantRepository;
    }

    public void notifyEvent(WorkOrder ticket,
                            WorkOrderTask task,
                            WorkOrderEnums.EventType eventType,
                            User operator,
                            String comment) {
        if (ticket == null || eventType == null) {
            return;
        }
        Map<String, Object> event = findEvent(ticket, eventType);
        if (event == null || !Boolean.TRUE.equals(event.get("enabled"))) {
            return;
        }
        Integer sourceId = toInteger(event.get("sourceId"));
        if (sourceId == null) {
            return;
        }
        Map<String, String> variables = variables(ticket, task, operator, comment);
        NotificationSendDto dto = new NotificationSendDto();
        dto.setSourceId(sourceId);
        dto.setTitle(WorkOrderSupport.render(String.valueOf(event.get("titleTemplate")), variables));
        dto.setContent(WorkOrderSupport.render(String.valueOf(event.get("contentTemplate")), variables));
        dto.setVariables(variables);
        String linkTemplate = event.get("linkTemplate") == null
                ? null : String.valueOf(event.get("linkTemplate"));
        dto.setLinkTemplate(StringUtils.trimToNull(linkTemplate));
        Runnable action = () -> sendSafely(ticket, eventType, dto);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private void sendSafely(WorkOrder ticket, WorkOrderEnums.EventType eventType,
                            NotificationSendDto dto) {
        try {
            notificationService.send(dto);
        } catch (RuntimeException e) {
            log.warn("工单通知发送失败: ticket={}, event={}, source={}, reason={}",
                    ticket.getCode(), eventType, dto.getSourceId(), e.getClass().getSimpleName());
        }
    }

    private Map<String, Object> findEvent(WorkOrder ticket, WorkOrderEnums.EventType eventType) {
        Map<String, Object> snapshot = WorkOrderSupport.map(ticket.getTemplateSnapshot());
        Object events = snapshot.get("notificationEvents");
        if (!(events instanceof List<?> list)) {
            return null;
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> map
                    && eventType.name().equals(String.valueOf(map.get("eventType")))) {
                Map<String, Object> result = new LinkedHashMap<>();
                map.forEach((key, value) -> result.put(String.valueOf(key), value));
                return result;
            }
        }
        return null;
    }

    private Map<String, String> variables(WorkOrder ticket,
                                          WorkOrderTask task,
                                          User operator,
                                          String comment) {
        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("ticket_id", ticket.getId() == null ? "" : String.valueOf(ticket.getId()));
        variables.put("ticket_no", StringUtils.defaultString(ticket.getCode()));
        variables.put("title", StringUtils.defaultString(ticket.getTitle()));
        variables.put("template_name", StringUtils.defaultString(ticket.getTemplateName()));
        variables.put("status", ticket.getStatus() == null ? "" : ticket.getStatus().name());
        variables.put("status_label",
                WorkOrderSupport.statusLabel(ticket.getStatus(), ticket.getCurrentNodeType()));
        variables.put("node_name", task == null
                ? StringUtils.defaultString(ticket.getCurrentNodeName())
                : StringUtils.defaultString(task.getNodeName()));
        variables.put("applicant_name", StringUtils.defaultString(ticket.getApplicantName()));
        variables.put("operator_name", operator == null
                ? "" : StringUtils.defaultString(operator.getName()));
        variables.put("comment", StringUtils.defaultString(comment));
        variables.put("priority", StringUtils.defaultString(ticket.getPriority()));
        variables.put("priority_label", WorkOrderSupport.priorityLabel(ticket.getPriority()));
        variables.put("due_at", WorkOrderSupport.date(ticket.getDueAt()));
        variables.put("assignee_names", assigneeNames(task));
        variables.put("detail_url", detailUrl(ticket));
        return variables;
    }

    private String assigneeNames(WorkOrderTask task) {
        if (task == null || task.getId() == null) {
            return "";
        }
        return participantRepository
                .findByTaskIdAndRoleAndActiveTrue(
                        task.getId(), WorkOrderEnums.ParticipantRole.ASSIGNEE)
                .stream()
                .map(participant -> StringUtils.defaultString(participant.getUserName()))
                .filter(StringUtils::isNotBlank)
                .distinct()
                .reduce((left, right) -> left + "、" + right)
                .orElse("");
    }

    private String detailUrl(WorkOrder ticket) {
        String base = StringUtils.trimToEmpty(publicBaseUrl).replaceAll("/+$", "");
        return base + "/#/service/low-code-page/work-order-detail?ticket_id=" + ticket.getId();
    }

    private Integer toInteger(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
