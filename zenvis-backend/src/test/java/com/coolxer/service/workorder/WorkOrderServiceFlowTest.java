package com.coolxer.service.workorder;

import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderAction;
import com.coolxer.dao.mysql.entity.WorkOrderAttachment;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.dao.mysql.repository.WorkOrderAttachmentRepository;
import com.coolxer.dao.mysql.repository.WorkOrderRepository;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkOrderServiceFlowTest {

    private final WorkOrderService service = new WorkOrderService(
            null, null, null, null, null, null, null, null,
            null, null, null, null, null);

    @Test
    void compatSelectionsFillEveryRuntimeNode() {
        WorkOrderTemplateVersion version = new WorkOrderTemplateVersion()
                .setWorkflowNodes("""
                        [{"nodeKey":"first","nodeName":"审批","nodeType":"APPROVAL",
                          "assigneeType":"FIXED","fixedUserIds":[1]},
                         {"nodeKey":"process","nodeName":"处理","nodeType":"PROCESS",
                          "assigneeType":"RUNTIME"},
                         {"nodeKey":"review","nodeName":"复核","nodeType":"REVIEW",
                          "assigneeType":"RUNTIME"}]
                        """);

        Map<String, List<Integer>> selections = ReflectionTestUtils.invokeMethod(
                service, "firstRuntimeSelections", version, 7);

        assertThat(selections)
                .containsEntry("process", List.of(7))
                .containsEntry("review", List.of(7))
                .doesNotContainKey("first");
    }

    @Test
    void compatSelectionsRequireAssigneeWhenRuntimeNodeExists() {
        WorkOrderTemplateVersion version = new WorkOrderTemplateVersion()
                .setWorkflowNodes("[{\"nodeKey\":\"process\",\"assigneeType\":\"RUNTIME\"}]");

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(
                service, "firstRuntimeSelections", version, null))
                .hasMessageContaining("必须提供办理人");
    }

    @Test
    void mapsLegacyStatusForOneSocAndBtw() {
        WorkOrderViews.ListItem pendingReview = new WorkOrderViews.ListItem();
        pendingReview.setStatus(WorkOrderEnums.Status.PENDING);
        pendingReview.setCurrentNodeType(WorkOrderEnums.NodeType.REVIEW);
        WorkOrderViews.ListItem processing = new WorkOrderViews.ListItem();
        processing.setStatus(WorkOrderEnums.Status.PROCESSING);
        WorkOrderViews.ListItem completed = new WorkOrderViews.ListItem();
        completed.setStatus(WorkOrderEnums.Status.COMPLETED);

        String oneSocReview = ReflectionTestUtils.invokeMethod(service, "legacyStatus",
                pendingReview, WorkOrderEnums.CompatSource.ONESOC);
        String oneSocProcessing = ReflectionTestUtils.invokeMethod(service, "legacyStatus",
                processing, WorkOrderEnums.CompatSource.ONESOC);
        String oneSocCompleted = ReflectionTestUtils.invokeMethod(service, "legacyStatus",
                completed, WorkOrderEnums.CompatSource.ONESOC);
        String btwProcessing = ReflectionTestUtils.invokeMethod(service, "legacyStatus",
                processing, WorkOrderEnums.CompatSource.BTW);
        String btwCompleted = ReflectionTestUtils.invokeMethod(service, "legacyStatus",
                completed, WorkOrderEnums.CompatSource.BTW);

        assertThat(oneSocReview).isEqualTo("PENDING_REVIEW");
        assertThat(oneSocProcessing).isEqualTo("IN_PROGRESS");
        assertThat(oneSocCompleted).isEqualTo("CLOSED");
        assertThat(btwProcessing).isEqualTo("PROCESSING");
        assertThat(btwCompleted).isEqualTo("COMPLETED");
    }

    @Test
    void cancelActionIsLimitedToApplicantOrSuperAdmin() {
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        WorkOrderService actionService = new WorkOrderService(
                null, null, null, null, null, null, null, null,
                null, accessService, null, null, null);
        WorkOrder ticket = new WorkOrder();
        ticket.setId(1);
        ticket.setApplicantId(7);
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        User applicant = new User();
        applicant.setId(7);
        User other = new User();
        other.setId(8);
        when(accessService.canCancel(ticket, applicant)).thenReturn(true);
        when(accessService.canCancel(ticket, other)).thenReturn(false);
        when(accessService.canManage(applicant)).thenReturn(false);
        when(accessService.canManage(other)).thenReturn(false);

        List<String> applicantActions = ReflectionTestUtils.invokeMethod(
                actionService, "availableActions", ticket, null, applicant);
        List<String> otherActions = ReflectionTestUtils.invokeMethod(
                actionService, "availableActions", ticket, null, other);

        assertThat(applicantActions).contains("CANCEL");
        assertThat(otherActions).doesNotContain("CANCEL");
    }

    @Test
    void draftWithoutCurrentTaskDoesNotOfferTransfer() {
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        WorkOrderService actionService = new WorkOrderService(
                null, null, null, null, null, null, null, null,
                null, accessService, null, null, null);
        WorkOrder ticket = new WorkOrder();
        ticket.setId(1);
        ticket.setApplicantId(99);
        ticket.setStatus(WorkOrderEnums.Status.DRAFT);
        User manager = new User();
        manager.setId(8);
        when(accessService.canManage(manager)).thenReturn(true);
        when(accessService.canCancel(ticket, manager)).thenReturn(false);

        List<String> actions = ReflectionTestUtils.invokeMethod(
                actionService, "availableActions", ticket, null, manager);

        assertThat(actions).doesNotContain("TRANSFER");
    }

    @Test
    void flowMergesSubmitTasksEventsAttachmentsAndPlaceholders() {
        WorkOrder ticket = new WorkOrder();
        ticket.setId(21);
        ticket.setApplicantName("张三");
        ticket.setStatus(WorkOrderEnums.Status.PROCESSING);
        ticket.setSubmittedAt(new Date(1000));
        ticket.setCurrentTaskId(202);
        ticket.setTemplateSnapshot("""
                {"workflowNodes":[
                  {"nodeKey":"approve","nodeName":"主管审批","nodeType":"APPROVAL",
                   "assigneeType":"RUNTIME"},
                  {"nodeKey":"process","nodeName":"安全处理","nodeType":"PROCESS",
                   "assigneeType":"RUNTIME"},
                  {"nodeKey":"review","nodeName":"复核确认","nodeType":"REVIEW",
                   "assigneeType":"RUNTIME"}
                ]}
                """);

        WorkOrderViews.TaskView first = new WorkOrderViews.TaskView();
        first.setId(201);
        first.setNodeIndex(0);
        first.setNodeType(WorkOrderEnums.NodeType.APPROVAL);
        first.setAttempt(1);
        first.setStatus(WorkOrderEnums.TaskStatus.COMPLETED);
        first.setDecision(WorkOrderEnums.Decision.RETURN);
        first.setAssigneeNames("李四");
        first.setHandlerName("李四");
        first.setComment("补充材料");
        WorkOrderViews.TaskView second = new WorkOrderViews.TaskView();
        second.setId(202);
        second.setNodeIndex(0);
        second.setNodeType(WorkOrderEnums.NodeType.APPROVAL);
        second.setAttempt(2);
        second.setStatus(WorkOrderEnums.TaskStatus.PENDING);
        second.setAssigneeNames("王五");

        WorkOrderViews.ActionView submit = new WorkOrderViews.ActionView();
        submit.setId(101);
        submit.setActionType(WorkOrderEnums.ActionType.SUBMIT);
        submit.setCreateTime(new Date(1000));
        WorkOrderViews.ActionView comment = new WorkOrderViews.ActionView();
        comment.setId(102);
        comment.setTaskId(201);
        comment.setActionType(WorkOrderEnums.ActionType.COMMENT);
        comment.setOperatorName("李四");
        comment.setComment("已补充");
        WorkOrderViews.AttachmentView eventAttachment = new WorkOrderViews.AttachmentView();
        eventAttachment.setId(301);
        eventAttachment.setActionId(102);
        eventAttachment.setFileName("说明.pdf");
        comment.setAttachments(List.of(eventAttachment));
        WorkOrderViews.AttachmentView submitAttachment = new WorkOrderViews.AttachmentView();
        submitAttachment.setId(300);
        submitAttachment.setActionId(101);
        submitAttachment.setFileName("申请材料.pdf");
        submit.setAttachments(List.of(submitAttachment));

        List<WorkOrderViews.FlowNode> flow = ReflectionTestUtils.invokeMethod(
                service, "buildFlow", ticket, List.of(first, second),
                List.of(submit, comment));

        assertThat(flow).hasSize(5);
        assertThat(flow.get(0).getKind()).isEqualTo("SUBMIT");
        assertThat(flow.get(0).getAttachments()).extracting(
                WorkOrderViews.AttachmentView::getFileName).containsExactly("申请材料.pdf");
        assertThat(flow.get(1).getAttempts()).hasSize(2);
        assertThat(flow.get(1).isCurrent()).isTrue();
        assertThat(flow.get(1).getEvents()).hasSize(1);
        assertThat(flow.get(1).getEvents().get(0).getAttachments()).hasSize(1);
        assertThat(flow.get(2).getStatusLabel()).isEqualTo("待开始");
        assertThat(flow.get(3).getStatusLabel()).isEqualTo("待开始");
        assertThat(flow.get(4).getKind()).isEqualTo("END");
        assertThat(flow.get(4).getStatusLabel()).isEqualTo("流程进行中");
        assertThat(flow).noneMatch(node -> "ATTACHMENTS".equals(node.getKind()));
    }

    @Test
    void attachmentsMustBelongToTicketAndCurrentUploader() {
        WorkOrderAttachmentRepository attachmentRepository =
                mock(WorkOrderAttachmentRepository.class);
        com.coolxer.dao.mysql.repository.WorkOrderActionRepository actionRepository =
                mock(com.coolxer.dao.mysql.repository.WorkOrderActionRepository.class);
        WorkOrderService attachmentService = new WorkOrderService(
                null, null, null, actionRepository, attachmentRepository, null, null, null,
                null, null, null, null, null);
        User user = new User();
        user.setId(7);
        WorkOrderAction action = new WorkOrderAction();
        action.setId(99);
        WorkOrderAttachment attachment = new WorkOrderAttachment();
        attachment.setId(1);
        attachment.setWorkOrderId(5);
        attachment.setUploaderId(7);
        attachment.setIsDelete(0);
        when(attachmentRepository.findByIdIn(List.of(1))).thenReturn(List.of(attachment));

        ReflectionTestUtils.invokeMethod(attachmentService, "bindAttachments",
                5, action, user, List.of(1));

        assertThat(attachment.getActionId()).isEqualTo(99);
        verify(attachmentRepository).saveAll(List.of(attachment));

        attachment.setWorkOrderId(6);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(
                attachmentService, "bindAttachments", 5, action, user, List.of(1)))
                .hasMessageContaining("不属于当前工单");
    }

    @Test
    void temporaryAttachmentsBindToTicketAndActionOnCreate() {
        WorkOrderAttachmentRepository attachmentRepository =
                mock(WorkOrderAttachmentRepository.class);
        com.coolxer.dao.mysql.repository.WorkOrderActionRepository actionRepository =
                mock(com.coolxer.dao.mysql.repository.WorkOrderActionRepository.class);
        WorkOrderService attachmentService = new WorkOrderService(
                null, null, null, actionRepository, attachmentRepository, null, null, null,
                null, null, null, null, null);
        User user = new User();
        user.setId(7);
        WorkOrderAction action = new WorkOrderAction();
        action.setId(100);
        WorkOrderAttachment attachment = new WorkOrderAttachment();
        attachment.setId(2);
        attachment.setWorkOrderId(WorkOrderConstants.TEMP_ATTACHMENT_WORK_ORDER_ID);
        attachment.setUploaderId(7);
        attachment.setIsDelete(0);
        when(attachmentRepository.findByIdIn(List.of(2))).thenReturn(List.of(attachment));

        ReflectionTestUtils.invokeMethod(attachmentService, "bindAttachments",
                5, action, user, List.of(2));

        assertThat(attachment.getWorkOrderId()).isEqualTo(5);
        assertThat(attachment.getActionId()).isEqualTo(100);
        verify(attachmentRepository).saveAll(List.of(attachment));
    }

    @Test
    void temporaryAttachmentsMustBeUploadedByCurrentUser() {
        WorkOrderAttachmentRepository attachmentRepository =
                mock(WorkOrderAttachmentRepository.class);
        com.coolxer.dao.mysql.repository.WorkOrderActionRepository actionRepository =
                mock(com.coolxer.dao.mysql.repository.WorkOrderActionRepository.class);
        WorkOrderService attachmentService = new WorkOrderService(
                null, null, null, actionRepository, attachmentRepository, null, null, null,
                null, null, null, null, null);
        User user = new User();
        user.setId(7);
        WorkOrderAction action = new WorkOrderAction();
        action.setId(100);
        WorkOrderAttachment attachment = new WorkOrderAttachment();
        attachment.setId(2);
        attachment.setUploaderId(8);
        attachment.setIsDelete(0);
        when(attachmentRepository.findByIdIn(List.of(2))).thenReturn(List.of(attachment));

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(
                attachmentService, "bindAttachments", 5, action, user, List.of(2)))
                .hasMessageContaining("不是当前用户上传");
    }

    @Test
    void onlyCommentActionAcceptsAttachments() {
        WorkOrderRepository workOrderRepository = mock(WorkOrderRepository.class);
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        WorkOrderService actionService = new WorkOrderService(
                workOrderRepository, null, null, null, null, null, null, null,
                null, accessService, null, null, null);
        WorkOrder ticket = new WorkOrder();
        ticket.setId(5);
        when(workOrderRepository.findById(5)).thenReturn(Optional.of(ticket));
        User user = new User();
        user.setId(7);
        WorkOrderRequest.Action request = new WorkOrderRequest.Action();
        request.setAction(WorkOrderEnums.ActionType.APPROVE);
        request.setAttachmentIds(List.of(1));
        request.setExpectedVersion(1L);

        assertThatThrownBy(() -> actionService.action(user, 5, request))
                .hasMessageContaining("只有评论动作");
    }
}
