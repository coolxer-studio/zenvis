package com.coolxer.service.workorder;

import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkOrderSchemaServiceTest {

    private final WorkOrderSchemaService service = new WorkOrderSchemaService();

    @Test
    void acceptsArrayOrBodyObject() {
        String array = "[{\"type\":\"input-text\",\"name\":\"subject\"}]";
        String object = "{\"body\":[{\"type\":\"textarea\",\"name\":\"description\"}]}";

        assertThat(service.normalizeFormSchema(array)).isEqualTo(array);
        assertThat(service.normalizeFormSchema(object))
                .isEqualTo("[{\"type\":\"textarea\",\"name\":\"description\"}]");
    }

    @Test
    void rejectsUnsafeComponentsAndEvents() {
        assertThatThrownBy(() -> service.normalizeFormSchema(
                "[{\"type\":\"custom\"}]"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("不支持组件");
        assertThatThrownBy(() -> service.normalizeFormSchema(
                "[{\"type\":\"iframe\",\"src\":\"https://example.com\"}]"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.normalizeFormSchema(
                "[{\"type\":\"input-text\",\"name\":\"a\",\"onEvent\":{}}]"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("onEvent");
        assertThatThrownBy(() -> service.normalizeFormSchema(
                "[{\"type\":\"input-text\",\"name\":\"a\",\"api\":\"/x\"}]"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("api");
        assertThatThrownBy(() -> service.normalizeFormSchema(
                "[{\"type\":\"input-text\",\"name\":\"a\",\"description\":\"javascript:alert(1)\"}]"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("不安全");
    }

    @Test
    void rejectsInvalidJsonAndBlankSchema() {
        assertThatThrownBy(() -> service.normalizeFormSchema(" "))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.normalizeFormSchema("{not-json}"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("JSON");
    }

    @Test
    void validatesRequiredFields() {
        String schema = "[{\"type\":\"input-text\",\"name\":\"subject\",\"required\":true}]";

        assertThatThrownBy(() -> service.validateRequired(schema, Map.of()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("subject");
        service.validateRequired(schema, Map.of("subject", "ok"));
        service.validateRequired(
                "[{\"type\":\"input-text\",\"name\":\"optional\"}]", Map.of());
    }

    @Test
    void injectsSystemFieldsRuntimeAssigneesAndBusinessPrefix() {
        WorkOrderTemplateVersion version = new WorkOrderTemplateVersion();
        version.setId(9);
        version.setDefaultPriority("HIGH");
        version.setPriorityOptions("[\"HIGH\",\"LOW\"]");
        version.setFormSchema("[{\"type\":\"textarea\",\"name\":\"description\",\"required\":true}]");
        version.setWorkflowNodes("""
                        [{"nodeKey":"approve","nodeName":"审批","nodeType":"APPROVAL",
                          "assigneeType":"FIXED","fixedUserIds":[1]},
                         {"nodeKey":"process","nodeName":"处理","nodeType":"PROCESS",
                          "assigneeType":"RUNTIME"}]
                        """);

        Map<String, Object> form = service.createForm(version, 9);

        assertThat(form).containsEntry("name", "work_order_create_submit_form");
        assertThat(form).containsEntry("closeDialogOnSubmit", true);
        assertThat(form).containsEntry("reload", WorkOrderSchemaService.WORKBENCH_RELOAD_TARGET);
        assertThat(form).doesNotContainKey("onEvent");
        assertThat(form.get("api")).isEqualTo(
                Map.of("method", "post", "url", "/zenvis/api/v1/work-order/add"));
        assertThat((List<?>) form.get("actions")).isEmpty();
        assertThat((Map<String, Object>) form.get("data"))
                .containsEntry("template_id", 9)
                .containsEntry("submit_after_create", true);
        List<Map<String, Object>> body = (List<Map<String, Object>>) form.get("body");
        assertThat(body).extracting(item -> item.get("name"))
                .contains("title", "priority",
                        "assignee_selections.process", "form_data.description",
                        "attachment_ids");
        Map<String, Object> templateId = body.stream()
                .filter(item -> "template_id".equals(item.get("name")))
                .findFirst()
                .orElseThrow();
        assertThat(templateId)
                .containsEntry("type", "select")
                .containsEntry("required", true);
        assertThat((Map<String, Object>) templateId.get("onEvent"))
                .containsKey("change");
        Map<String, Object> assignee = body.stream()
                .filter(item -> "assignee_selections.process".equals(item.get("name")))
                .findFirst()
                .orElseThrow();
        assertThat(assignee.get("required")).isEqualTo(true);
        assertThat(assignee)
                .containsEntry("joinValues", false)
                .containsEntry("extractValue", true);
        Map<String, Object> observer = body.stream()
                .filter(item -> "observer_user_ids".equals(item.get("name")))
                .findFirst()
                .orElseThrow();
        assertThat(observer)
                .containsEntry("joinValues", false)
                .containsEntry("extractValue", true);
        Map<String, Object> attachment = body.stream()
                .filter(item -> "attachment_ids".equals(item.get("name")))
                .findFirst()
                .orElseThrow();
        assertThat(attachment)
                .containsEntry("type", "input-file")
                .containsEntry("multiple", true)
                .containsEntry("valueField", "attachment_id");
        assertThat((Map<String, Object>) attachment.get("receiver"))
                .containsEntry("url", "/zenvis/api/v1/work-order/attachment/upload-temp")
                .containsEntry("dataType", "form-data");
    }

    @Test
    void createPickerFormOnlyExposesTemplateSelection() {
        Map<String, Object> form = service.createPickerForm();

        assertThat(form)
                .containsEntry("name", "work_order_create_submit_form")
                .containsEntry("closeDialogOnSubmit", true)
                .containsEntry("reload", WorkOrderSchemaService.WORKBENCH_RELOAD_TARGET)
                .doesNotContainKey("onEvent");
        assertThat((List<?>) form.get("actions")).isEmpty();
        List<Map<String, Object>> body = (List<Map<String, Object>>) form.get("body");
        assertThat(body).hasSize(1);
        Map<String, Object> templateId = body.get(0);
        assertThat(templateId)
                .containsEntry("type", "select")
                .containsEntry("name", "template_id")
                .containsEntry("required", true)
                .containsEntry("source", "/zenvis/api/v1/work-order/template/options");
        Map<String, Object> change = (Map<String, Object>) ((Map<String, Object>) templateId
                .get("onEvent")).get("change");
        List<Map<String, Object>> actions = (List<Map<String, Object>>) change.get("actions");
        assertThat(actions).hasSize(2);
        assertThat(actions.get(0))
                .containsEntry("actionType", "setValue")
                .containsEntry("componentName", "work_order_create_form");
        assertThat(actions.get(1))
                .containsEntry("actionType", "reload")
                .containsEntry("target", "work_order_create_form");
    }

    @Test
    void detailFormUsesBusinessFieldPrefixAndStaticMode() {
        WorkOrderTemplateVersion version = new WorkOrderTemplateVersion();
        version.setFormSchema("[{\"type\":\"input-text\",\"name\":\"subject\"}]");
        com.coolxer.dao.mysql.entity.WorkOrder ticket =
                new com.coolxer.dao.mysql.entity.WorkOrder();
        ticket.setId(3);
        ticket.setCode("WO-1");
        ticket.setTitle("标题");
        ticket.setPriority("HIGH");
        ticket.setFormData("{\"subject\":\"业务值\"}");

        Map<String, Object> form = service.detailForm(ticket, version);

        assertThat(form.get("static")).isEqualTo(true);
        assertThat(form.get("wrapWithPanel")).isEqualTo(false);
        assertThat((List<?>) form.get("actions")).isEmpty();
        List<Map<String, Object>> body = (List<Map<String, Object>>) form.get("body");
        assertThat(body).extracting(item -> item.get("name"))
                .contains("title", "form_data.subject");
    }

    @Test
    void commentActionAllowsOptionalAttachmentUpload() {
        com.coolxer.dao.mysql.entity.WorkOrder ticket =
                new com.coolxer.dao.mysql.entity.WorkOrder();
        ticket.setId(11);
        ticket.setLockVersion(3L);
        com.coolxer.dao.mysql.entity.WorkOrderTask task =
                new com.coolxer.dao.mysql.entity.WorkOrderTask();
        task.setRequireComment(false);

        Map<String, Object> comment = service.actionForm(
                ticket, task, com.coolxer.commons.enums.WorkOrderEnums.ActionType.COMMENT);
        Map<String, Object> approve = service.actionForm(
                ticket, task, com.coolxer.commons.enums.WorkOrderEnums.ActionType.APPROVE);

        List<Map<String, Object>> commentBody =
                (List<Map<String, Object>>) comment.get("body");
        Map<String, Object> upload = commentBody.stream()
                .filter(item -> "attachment_ids".equals(item.get("name")))
                .findFirst()
                .orElseThrow();
        assertThat(upload)
                .containsEntry("type", "input-file")
                .containsEntry("multiple", true)
                .containsEntry("joinValues", false)
                .containsEntry("extractValue", true)
                .containsEntry("valueField", "attachment_id");
        assertThat((Map<String, Object>) upload.get("receiver"))
                .containsEntry("method", "post")
                .containsEntry("url",
                        "/zenvis/api/v1/work-order/11/attachment/upload")
                .containsEntry("dataType", "form-data");
        assertThat((List<?>) comment.get("actions")).isEmpty();
        assertThat((List<?>) approve.get("actions")).isEmpty();
        assertThat(comment)
                .containsEntry("reload", WorkOrderSchemaService.DETAIL_RELOAD_TARGET)
                .doesNotContainKey("onEvent");
        assertThat(approve)
                .containsEntry("reload", WorkOrderSchemaService.DETAIL_RELOAD_TARGET)
                .doesNotContainKey("onEvent");
        assertThat((List<Map<String, Object>>) approve.get("body"))
                .extracting(item -> item.get("name"))
                .doesNotContain("attachment_ids");
    }

    @Test
    void submitFormAllowsOptionalAttachmentUpload() {
        com.coolxer.dao.mysql.entity.WorkOrder ticket =
                new com.coolxer.dao.mysql.entity.WorkOrder();
        ticket.setId(12);

        Map<String, Object> form = service.submitForm(ticket);

        assertThat(form).containsEntry("name", "work_order_create_submit_form");
        assertThat(form.get("api")).isEqualTo(Map.of(
                "method", "post", "url", "/zenvis/api/v1/work-order/12/submit"));
        assertThat((List<?>) form.get("actions")).isEmpty();
        assertThat(form)
                .containsEntry("reload", WorkOrderSchemaService.WORKBENCH_RELOAD_TARGET)
                .doesNotContainKey("onEvent");
        List<Map<String, Object>> body = (List<Map<String, Object>>) form.get("body");
        assertThat(body).extracting(item -> item.get("name"))
                .containsExactly("comment", "attachment_ids");
    }

    @Test
    void editFormReloadsAllWorkbenchLists() {
        com.coolxer.dao.mysql.entity.WorkOrder ticket =
                new com.coolxer.dao.mysql.entity.WorkOrder();
        ticket.setId(13);
        ticket.setTitle("草稿");
        ticket.setPriority("MEDIUM");
        WorkOrderTemplateVersion version = new WorkOrderTemplateVersion();
        version.setFormSchema("[]");

        Map<String, Object> form = service.editForm(ticket, version, List.of());

        assertThat(form)
                .containsEntry("reload", WorkOrderSchemaService.WORKBENCH_RELOAD_TARGET)
                .doesNotContainKey("onEvent");
        assertThat(form.get("api")).isEqualTo(
                Map.of("method", "post", "url", "/zenvis/api/v1/work-order/13/update"));
    }
}
