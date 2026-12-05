package com.coolxer.model.workorder;

import com.coolxer.utils.JacksonUtil;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WorkOrderViewsJsonTest {

    @Test
    void templateSummaryUsesSnakeCaseKeys() {
        WorkOrderViews.VersionView version = new WorkOrderViews.VersionView();
        version.setVersion(1);
        version.setFormSchema("[]");
        version.setWorkflowNodesText("[]");
        version.setNotificationEventsText("[]");
        version.setVisibleUserIds(java.util.List.of());
        version.setDefaultObserverUserIds(java.util.List.of());

        WorkOrderViews.TemplateSummary summary = new WorkOrderViews.TemplateSummary();
        summary.setId(1);
        summary.setCode("general-approval");
        summary.setPublishedVersion(version);

        String json = JacksonUtil.toJson(summary);

        assertThat(json)
                .contains("\"published_version\":{")
                .contains("\"form_schema\"")
                .contains("\"workflow_nodes_text\"")
                .contains("\"notification_events_text\"")
                .contains("\"visible_user_ids\"")
                .contains("\"default_observer_user_ids\"")
                .doesNotContain("publishedVersion")
                .doesNotContain("formSchema")
                .doesNotContain("workflowNodesText");
    }

    @Test
    void listItemUsesSnakeCaseActionFlags() {
        WorkOrderViews.ListItem item = new WorkOrderViews.ListItem();
        item.setId(1);
        item.setCanCancel(true);
        item.setCanTransfer(false);

        String json = JacksonUtil.toJson(item);

        assertThat(json)
                .contains("\"can_cancel\":true")
                .contains("\"can_transfer\":false")
                .doesNotContain("canCancel")
                .doesNotContain("canTransfer");
    }

    @Test
    void detailFlowAndAttachmentBindingsUseSnakeCaseKeys() {
        WorkOrderViews.AttachmentView attachment = new WorkOrderViews.AttachmentView();
        attachment.setId(8);
        attachment.setAttachmentId(8);
        attachment.setActionId(3);
        WorkOrderViews.ActionView action = new WorkOrderViews.ActionView();
        action.setId(3);
        action.setAttachments(java.util.List.of(attachment));
        WorkOrderViews.FlowAttempt attempt = new WorkOrderViews.FlowAttempt();
        attempt.setAttempt(2);
        attempt.setStatusLabel("已通过");
        WorkOrderViews.FlowNode node = new WorkOrderViews.FlowNode();
        node.setKindLabel("审批");
        node.setStatusLabel("待审批");
        node.setAttempts(java.util.List.of(attempt));
        WorkOrderViews.SubmissionView submission = new WorkOrderViews.SubmissionView();
        submission.setComment("提交说明");
        submission.setAttachments(java.util.List.of(attachment));
        WorkOrderViews.Detail detail = new WorkOrderViews.Detail();
        detail.setActions(java.util.List.of(action));
        detail.setSubmission(submission);
        detail.setFlow(java.util.List.of(node));

        String json = JacksonUtil.toJson(detail);

        assertThat(json)
                .contains("\"flow\":[")
                .contains("\"kind_label\":\"审批\"")
                .contains("\"status_label\":\"待审批\"")
                .contains("\"attempts\":[")
                .contains("\"submission\":{")
                .contains("\"comment\":\"提交说明\"")
                .contains("\"attachments\":[")
                .contains("\"attachment_id\":8")
                .contains("\"action_id\":3")
                .doesNotContain("kindLabel")
                .doesNotContain("statusLabel")
                .doesNotContain("actionId");
    }
}
