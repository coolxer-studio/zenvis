package com.coolxer.service.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.configuration.JacksonConfig;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.utils.JacksonUtil;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WorkOrderRequestJsonTest {

    @Test
    void workflowNodesUseCamelCaseContract() throws Exception {
        String body = """
                {
                  "name": "测试模板",
                  "workflow_nodes": [
                    {
                      "nodeKey": "approve",
                      "nodeName": "审批",
                      "nodeType": "APPROVAL",
                      "assigneeType": "RUNTIME",
                      "fixedUserIds": [],
                      "returnTarget": "SELF",
                      "allowReject": true,
                      "requireComment": true,
                      "resultSchema": ""
                    }
                  ]
                }
                """;

        WorkOrderRequest.Version version = JacksonConfig.OBJECT_MAPPER
                .readValue(body, WorkOrderRequest.Version.class);

        WorkOrderRequest.Node node = version.getWorkflowNodes().get(0);
        assertThat(node.getNodeKey()).isEqualTo("approve");
        assertThat(node.getNodeType()).isEqualTo(WorkOrderEnums.NodeType.APPROVAL);
        assertThat(node.getAssigneeType()).isEqualTo(WorkOrderEnums.AssigneeType.RUNTIME);
        assertThat(node.getReturnTarget()).isEqualTo(WorkOrderEnums.ReturnTarget.SELF);
        assertThat(JacksonUtil.toJson(version.getWorkflowNodes()))
                .contains("\"nodeKey\":\"approve\"")
                .doesNotContain("node_key");
    }

    @Test
    void notificationEventsUseCamelCaseContract() throws Exception {
        String body = """
                {
                  "name": "测试模板",
                  "notification_events": [
                    {
                      "eventType": "SUBMITTED",
                      "enabled": false,
                      "sourceId": null,
                      "titleTemplate": "{title}",
                      "contentTemplate": "{ticket_no}",
                      "linkTemplate": "/#/service/low-code-page/work-order-detail?ticket_id={ticket_id}"
                    }
                  ]
                }
                """;

        WorkOrderRequest.Version version = JacksonConfig.OBJECT_MAPPER
                .readValue(body, WorkOrderRequest.Version.class);

        WorkOrderRequest.NotificationEvent event = version.getNotificationEvents().get(0);
        assertThat(event.getEventType()).isEqualTo(WorkOrderEnums.EventType.SUBMITTED);
        assertThat(JacksonUtil.toJson(version.getNotificationEvents()))
                .contains("\"eventType\":\"SUBMITTED\"")
                .contains("\"titleTemplate\"")
                .doesNotContain("event_type");
    }

    @Test
    void templateVersionAcceptsEditorArrayPayload() throws Exception {
        String body = """
                {
                  "name": "通用审批",
                  "priority_options": ["CRITICAL", "HIGH", "MEDIUM", "LOW"],
                  "default_priority": "MEDIUM",
                  "sla_hours": 24,
                  "form_schema": "[]",
                  "workflow_nodes": [
                    {
                      "nodeKey": "approve",
                      "nodeName": "审批",
                      "nodeType": "APPROVAL",
                      "assigneeType": "RUNTIME",
                      "fixedUserIds": [],
                      "returnTarget": "SELF",
                      "allowReject": true,
                      "requireComment": true,
                      "resultSchema": ""
                    }
                  ],
                  "notification_events": [],
                  "visible_user_ids": [2, 3],
                  "default_observer_user_ids": [4]
                }
                """;

        WorkOrderRequest.Version version = JacksonConfig.OBJECT_MAPPER
                .readValue(body, WorkOrderRequest.Version.class);

        assertThat(version.getPriorityOptions())
                .containsExactly("CRITICAL", "HIGH", "MEDIUM", "LOW");
        assertThat(version.getWorkflowNodes()).hasSize(1);
        assertThat(version.getWorkflowNodes().get(0).getNodeKey()).isEqualTo("approve");
        assertThat(version.getVisibleUserIds()).containsExactly(2, 3);
        assertThat(version.getDefaultObserverUserIds()).containsExactly(4);
    }

    @Test
    void submitAndCommentAcceptAttachmentIds() throws Exception {
        WorkOrderRequest.Create create = JacksonConfig.OBJECT_MAPPER.readValue(
                "{\"template_id\":1,\"title\":\"申请单\",\"attachment_ids\":[1,2]}",
                WorkOrderRequest.Create.class);
        WorkOrderRequest.Submit submit = JacksonConfig.OBJECT_MAPPER.readValue(
                "{\"comment\":\"请在提交时查看\",\"attachment_ids\":[3,5]}",
                WorkOrderRequest.Submit.class);
        WorkOrderRequest.Action comment = JacksonConfig.OBJECT_MAPPER.readValue(
                "{\"action\":\"COMMENT\",\"comment\":\"补充材料\","
                        + "\"attachment_ids\":[7],\"expected_version\":2}",
                WorkOrderRequest.Action.class);

        assertThat(create.getAttachmentIds()).containsExactly(1, 2);
        assertThat(submit.getAttachmentIds()).containsExactly(3, 5);
        assertThat(comment.getAttachmentIds()).containsExactly(7);
        assertThat(JacksonUtil.toJson(comment))
                .contains("\"attachment_ids\":[7]")
                .doesNotContain("attachmentIds");
    }
}
