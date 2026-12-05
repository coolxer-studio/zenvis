package com.coolxer.service.workorder;

import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.configuration.JacksonConfig;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderTask;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.utils.JacksonUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AMIS 表单 Schema 校验和系统字段注入。
 */
@Service
public class WorkOrderSchemaService {

    public static final String CREATE_DIALOG_FORM_NAME = "work_order_create_submit_form";
    public static final String CREATE_DIALOG_SERVICE_NAME = "work_order_create_form";
    public static final String DETAIL_RELOAD_TARGET = "work_order_detail";
    public static final String WORKBENCH_RELOAD_TARGET =
            "work_order_stats,workbench_todo,workbench_applied,workbench_involved,workbench_observed";

    private static final Set<String> ALLOWED_TYPES = Set.of(
            "input-text", "textarea", "input-number", "select", "radios", "checkboxes",
            "input-date", "input-datetime", "input-time", "switch", "group", "grid",
            "hbox", "vbox", "panel", "collapse", "divider", "static", "property",
            "input-table", "input-array", "input-color", "input-rating", "input-range",
            "fieldset");
    private static final Set<String> CONTAINER_TYPES = Set.of(
            "group", "grid", "hbox", "vbox", "panel", "collapse", "fieldset");
    private static final Set<String> FORBIDDEN_KEYS = Set.of(
            "onEvent", "onChange", "onClick", "onMouseEnter", "onMouseLeave",
            "api", "initApi", "schemaApi", "sourceApi", "iframe", "html", "script");

    public String normalizeFormSchema(String schema) {
        return normalize(schema, WorkOrderConstants.MAX_SCHEMA_BYTES, "业务表单 Schema");
    }

    public String normalizeResultSchema(String schema) {
        if (StringUtils.isBlank(schema)) {
            return null;
        }
        return normalize(schema, WorkOrderConstants.MAX_RESULT_SCHEMA_BYTES, "结果表单 Schema");
    }

    public JsonNode parseBody(String schema) {
        if (StringUtils.isBlank(schema)) {
            return JacksonConfig.OBJECT_MAPPER.createArrayNode();
        }
        try {
            JsonNode root = JacksonConfig.OBJECT_MAPPER.readTree(schema);
            JsonNode body = root.isArray() ? root : root.get("body");
            return body == null || !body.isArray()
                    ? JacksonConfig.OBJECT_MAPPER.createArrayNode()
                    : body;
        } catch (Exception e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "表单 Schema 无法解析");
        }
    }

    public void validateRequired(String schema, Map<String, Object> data) {
        JsonNode body = parseBody(schema);
        for (String name : requiredNames(body, true)) {
            Object value = data == null ? null : data.get(name);
            if (value == null || (value instanceof String text && text.isBlank())
                    || (value instanceof List<?> list && list.isEmpty())) {
                throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(),
                        "必填字段未填写：" + name);
            }
        }
    }

    public void validateResultRequired(String schema, Map<String, Object> data) {
        validateRequired(schema, data);
    }

    public Map<String, Object> createForm(WorkOrderTemplateVersion version, Integer templateId) {
        Map<String, Object> form = baseForm("/zenvis/api/v1/work-order/add");
        form.put("name", CREATE_DIALOG_FORM_NAME);
        form.put("closeDialogOnSubmit", true);
        form.put("reload", WORKBENCH_RELOAD_TARGET);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("template_id", templateId);
        data.put("priority", version.getDefaultPriority());
        data.put("submit_after_create", true);
        form.put("data", data);
        List<Object> body = new ArrayList<>();
        body.add(templateSelect());
        body.add(hidden("submit_after_create", true));
        body.add(inputText("title", "工单标题", true, WorkOrderConstants.MAX_TITLE_LENGTH));
        body.add(prioritySelect(version));
        body.add(inputDatetime("due_at", "截止时间", false));
        body.add(userSelect("observer_user_ids", "观察人", false));
        appendRuntimeAssignees(body, version);
        appendBusinessItems(body, version.getFormSchema());
        body.add(temporaryAttachmentInput());
        form.put("body", body);
        return form;
    }

    public Map<String, Object> createPickerForm() {
        Map<String, Object> form = baseForm("/zenvis/api/v1/work-order/add");
        form.put("name", CREATE_DIALOG_FORM_NAME);
        form.put("closeDialogOnSubmit", true);
        form.put("reload", WORKBENCH_RELOAD_TARGET);
        form.put("data", Map.of("submit_after_create", false));
        List<Object> body = new ArrayList<>();
        body.add(templateSelect());
        form.put("body", body);
        return form;
    }

    public Map<String, Object> editForm(WorkOrder ticket,
                                        WorkOrderTemplateVersion version,
                                        List<WorkOrderViews.UserOption> observers) {
        Map<String, Object> form = baseForm(
                "/zenvis/api/v1/work-order/" + ticket.getId() + "/update");
        Map<String, Object> data = ticketData(ticket);
        data.put("observer_user_ids", observers == null ? List.of()
                : observers.stream().map(WorkOrderViews.UserOption::getId).toList());
        data.put("assignee_selections",
                WorkOrderSupport.assigneeSelections(ticket.getAssigneeSelections()));
        form.put("data", data);
        List<Object> body = new ArrayList<>();
        body.add(inputText("title", "工单标题", true, WorkOrderConstants.MAX_TITLE_LENGTH));
        body.add(prioritySelect(version));
        body.add(inputDatetime("due_at", "截止时间", false));
        body.add(userSelect("observer_user_ids", "观察人", false));
        appendRuntimeAssignees(body, version);
        appendBusinessItems(body, version.getFormSchema());
        form.put("body", body);
        form.put("reload", WORKBENCH_RELOAD_TARGET);
        return form;
    }

    public Map<String, Object> detailForm(WorkOrder ticket, WorkOrderTemplateVersion version) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("type", "form");
        form.put("static", true);
        form.put("wrapWithPanel", false);
        form.put("actions", List.of());
        form.put("data", ticketData(ticket));
        List<Object> body = new ArrayList<>();
        body.add(property("title", "工单标题", "${title}"));
        body.add(property("priority", "优先级", "${priority}"));
        body.add(property("due_at", "截止时间", "${due_at|default:'-'}"));
        body.add(property("source", "来源", "${source|default:'-'}"));
        appendBusinessStatic(body, version.getFormSchema());
        form.put("body", body);
        return form;
    }

    public Map<String, Object> actionForm(WorkOrder ticket,
                                          WorkOrderTask task,
                                          WorkOrderEnums.ActionType action) {
        Map<String, Object> form = baseForm(
                "/zenvis/api/v1/work-order/" + ticket.getId() + "/action");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("action", action.name());
        data.put("expected_version", ticket.getLockVersion());
        form.put("data", data);
        List<Object> body = new ArrayList<>();
        body.add(hidden("action", action.name()));
        body.add(hidden("expected_version", ticket.getLockVersion()));
        body.add(textarea("comment", "办理意见", requiresComment(task, action)));
        appendResultItems(body, task.getResultSchema());
        if (action == WorkOrderEnums.ActionType.COMMENT) {
            body.add(attachmentInput(ticket.getId()));
        }
        form.put("body", body);
        form.put("reload", DETAIL_RELOAD_TARGET);
        return form;
    }

    public Map<String, Object> submitForm(WorkOrder ticket) {
        Map<String, Object> form = baseForm(
                "/zenvis/api/v1/work-order/" + ticket.getId() + "/submit");
        form.put("name", CREATE_DIALOG_FORM_NAME);
        List<Object> body = new ArrayList<>();
        body.add(textarea("comment", "提交说明", false));
        body.add(attachmentInput(ticket.getId()));
        form.put("body", body);
        form.put("reload", WORKBENCH_RELOAD_TARGET);
        return form;
    }

    public Map<String, Object> ticketData(WorkOrder ticket) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", ticket.getId());
        data.put("code", ticket.getCode());
        data.put("title", ticket.getTitle());
        data.put("priority", ticket.getPriority());
        data.put("status", ticket.getStatus());
        data.put("source", ticket.getSource());
        data.put("due_at", ticket.getDueAt());
        data.put("form_data", formData(ticket));
        return data;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> formData(WorkOrder ticket) {
        if (StringUtils.isBlank(ticket.getFormData())) {
            return new LinkedHashMap<>();
        }
        return JacksonUtil.toMap(ticket.getFormData(),
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                });
    }

    private String normalize(String schema, int maxBytes, String label) {
        if (StringUtils.isBlank(schema)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), label + "不能为空");
        }
        if (schema.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), label + "过大");
        }
        JsonNode root;
        try {
            root = JacksonConfig.OBJECT_MAPPER.readTree(schema);
        } catch (Exception e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), label + "不是有效 JSON");
        }
        JsonNode body = root.isArray() ? root : root.get("body");
        if (body == null || !body.isArray()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    label + "必须是数组或包含 body 数组的表单对象");
        }
        if (body.size() > WorkOrderConstants.MAX_FIELDS) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    label + "字段数量不能超过 " + WorkOrderConstants.MAX_FIELDS);
        }
        validateNode(body, 0);
        return body.toString();
    }

    private void validateNode(JsonNode node, int depth) {
        if (depth > 20) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "表单 Schema 嵌套过深");
        }
        if (node.isArray()) {
            node.forEach(child -> validateNode(child, depth + 1));
            return;
        }
        if (!node.isObject()) {
            return;
        }
        ObjectNode object = (ObjectNode) node;
        object.fieldNames().forEachRemaining(key -> {
            if (FORBIDDEN_KEYS.contains(key) || isEventKey(key)) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "表单 Schema 不允许使用字段：" + key);
            }
        });
        String type = object.path("type").asText("");
        if (StringUtils.isNotBlank(type) && !ALLOWED_TYPES.contains(type)) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "表单 Schema 不支持组件：" + type);
        }
        object.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            if (value.isTextual()) {
                String text = value.asText("").toLowerCase();
                if (text.contains("javascript:") || text.contains("data:text/html")) {
                    throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                            "表单 Schema 包含不安全地址");
                }
            }
            if (value.isContainerNode()) {
                validateNode(value, depth + 1);
            }
        });
    }

    private boolean isEventKey(String key) {
        return key.length() > 2 && key.startsWith("on")
                && Character.isUpperCase(key.charAt(2));
    }

    private void appendRuntimeAssignees(List<Object> body, WorkOrderTemplateVersion version) {
        for (Map<String, Object> node : nodes(version.getWorkflowNodes())) {
            if (!WorkOrderEnums.AssigneeType.RUNTIME.name().equals(String.valueOf(node.get("assigneeType")))) {
                continue;
            }
            String nodeKey = String.valueOf(node.get("nodeKey"));
            String nodeName = String.valueOf(node.get("nodeName"));
            Map<String, Object> item = userSelect(
                    "assignee_selections." + nodeKey, "办理人：" + nodeName, true);
            item.put("description", "该节点为运行时选择办理人，至少选择一人");
            body.add(item);
        }
    }

    private void appendBusinessItems(List<Object> body, String schema) {
        JsonNode items = parseBody(schema);
        for (JsonNode item : items) {
            JsonNode copy = item.deepCopy();
            prefixNames(copy, true, "form_data.");
            body.add(JacksonConfig.OBJECT_MAPPER.convertValue(copy, Map.class));
        }
    }

    private void appendBusinessStatic(List<Object> body, String schema) {
        JsonNode items = parseBody(schema);
        for (JsonNode item : items) {
            JsonNode copy = item.deepCopy();
            prefixNames(copy, true, "form_data.");
            body.add(JacksonConfig.OBJECT_MAPPER.convertValue(copy, Map.class));
        }
    }

    private void appendResultItems(List<Object> body, String schema) {
        if (StringUtils.isBlank(schema)) {
            return;
        }
        JsonNode items = parseBody(schema);
        for (JsonNode item : items) {
            JsonNode copy = item.deepCopy();
            prefixNames(copy, true, "result_data.");
            body.add(JacksonConfig.OBJECT_MAPPER.convertValue(copy, Map.class));
        }
    }

    private void prefixNames(JsonNode node, boolean topLevel, String prefix) {
        if (node.isArray()) {
            node.forEach(child -> prefixNames(child, true, prefix));
            return;
        }
        if (!node.isObject()) {
            return;
        }
        ObjectNode object = (ObjectNode) node;
        if (topLevel && object.hasNonNull("name")) {
            String name = object.get("name").asText();
            if (StringUtils.isNotBlank(name) && !name.contains(".")) {
                object.put("name", prefix + name);
            }
        }
        String type = object.path("type").asText("");
        if ("input-table".equals(type)) {
            return;
        }
        JsonNode body = object.get("body");
        if (body != null && body.isArray()) {
            body.forEach(child -> prefixNames(child, CONTAINER_TYPES.contains(type), prefix));
        }
        JsonNode items = object.get("items");
        if (items != null && items.isArray()) {
            items.forEach(child -> prefixNames(child, CONTAINER_TYPES.contains(type), prefix));
        }
    }

    private List<String> requiredNames(JsonNode body, boolean topLevel) {
        List<String> names = new ArrayList<>();
        if (body == null) {
            return names;
        }
        for (JsonNode item : body) {
            if (item.isObject()) {
                String name = item.path("name").asText("");
                if (topLevel && item.path("required").asBoolean(false) && StringUtils.isNotBlank(name)) {
                    names.add(name);
                }
                String type = item.path("type").asText("");
                if (CONTAINER_TYPES.contains(type)) {
                    JsonNode children = item.has("body") ? item.get("body") : item.get("items");
                    names.addAll(requiredNames(children, true));
                }
            }
        }
        return names;
    }

    private boolean requiresComment(WorkOrderTask task, WorkOrderEnums.ActionType action) {
        if (Boolean.TRUE.equals(task.getRequireComment())) {
            return true;
        }
        if (action == WorkOrderEnums.ActionType.RETURN
                || action == WorkOrderEnums.ActionType.REJECT
                || action == WorkOrderEnums.ActionType.COMPLETE) {
            return true;
        }
        return false;
    }

    private Map<String, Object> baseForm(String api) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("type", "form");
        form.put("api", Map.of("method", "post", "url", api));
        form.put("actions", List.of());
        form.put("body", new ArrayList<>());
        return form;
    }

    private Map<String, Object> hidden(String name, Object value) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "hidden");
        item.put("name", name);
        item.put("value", value);
        return item;
    }

    private Map<String, Object> inputText(String name, String label, boolean required, int maxLength) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "input-text");
        item.put("name", name);
        item.put("label", label);
        item.put("required", required);
        item.put("maxLength", maxLength);
        return item;
    }

    private Map<String, Object> textarea(String name, String label, boolean required) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "textarea");
        item.put("name", name);
        item.put("label", label);
        item.put("required", required);
        item.put("maxLength", 4000);
        return item;
    }

    private Map<String, Object> inputDatetime(String name, String label, boolean required) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "input-datetime");
        item.put("name", name);
        item.put("label", label);
        item.put("required", required);
        item.put("format", "YYYY-MM-DD HH:mm:ss");
        item.put("inputFormat", "YYYY-MM-DD HH:mm:ss");
        return item;
    }

    private Map<String, Object> prioritySelect(WorkOrderTemplateVersion version) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "select");
        item.put("name", "priority");
        item.put("label", "优先级");
        item.put("required", true);
        item.put("options", priorities(version).stream()
                .map(value -> Map.of("label", value, "value", value))
                .toList());
        return item;
    }

    private Map<String, Object> templateSelect() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "select");
        item.put("name", "template_id");
        item.put("label", "工单模板");
        item.put("required", true);
        item.put("searchable", true);
        item.put("clearable", false);
        item.put("labelField", "name");
        item.put("valueField", "id");
        item.put("source", "/zenvis/api/v1/work-order/template/options");
        item.put("description", "仅显示当前用户可见且已发布的模板");
        item.put("onEvent", Map.of("change", Map.of("actions", List.of(
                Map.of("actionType", "setValue",
                        "componentName", CREATE_DIALOG_SERVICE_NAME,
                        "args", Map.of("value", Map.of("template_id", "${template_id}"))),
                Map.of("actionType", "reload", "target", CREATE_DIALOG_SERVICE_NAME)
        ))));
        return item;
    }

    private Map<String, Object> userSelect(String name, String label, boolean required) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "select");
        item.put("name", name);
        item.put("label", label);
        item.put("required", required);
        item.put("multiple", true);
        item.put("joinValues", false);
        item.put("extractValue", true);
        item.put("searchable", true);
        item.put("labelField", "name");
        item.put("valueField", "id");
        item.put("source", Map.of(
                "method", "get",
                "url", "/zenvis/api/v1/work-order/options/users?limit=200",
                "adaptor", "return payload.data || [];"));
        return item;
    }

    private Map<String, Object> property(String name, String label, String content) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "property");
        item.put("name", name);
        item.put("label", label);
        item.put("content", content);
        return item;
    }

    private Map<String, Object> attachmentInput(Integer ticketId) {
        return attachmentInput("/zenvis/api/v1/work-order/" + ticketId
                + "/attachment/upload");
    }

    private Map<String, Object> temporaryAttachmentInput() {
        return attachmentInput("/zenvis/api/v1/work-order/attachment/upload-temp");
    }

    private Map<String, Object> attachmentInput(String uploadUrl) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "input-file");
        item.put("name", "attachment_ids");
        item.put("label", "附件（可选）");
        item.put("multiple", true);
        item.put("maxLength", 20);
        item.put("maxSize", 20971520);
        item.put("useChunk", false);
        item.put("autoUpload", true);
        item.put("joinValues", false);
        item.put("extractValue", true);
        item.put("valueField", "attachment_id");
        item.put("nameField", "file_name");
        item.put("urlField", "download_url");
        item.put("accept", ".png,.jpg,.jpeg,.gif,.webp,.pdf,.txt,.csv,.log,.json,"
                + ".xlsx,.xls,.docx,.doc,.zip");
        item.put("receiver", Map.of(
                "method", "post",
                "url", uploadUrl,
                "dataType", "form-data"));
        item.put("description", "单文件不超过 20MB，单工单最多 20 个附件");
        return item;
    }

    private List<String> priorities(WorkOrderTemplateVersion version) {
        if (StringUtils.isBlank(version.getPriorityOptions())) {
            return WorkOrderConstants.DEFAULT_PRIORITIES;
        }
        return JacksonUtil.toList(version.getPriorityOptions(),
                new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
                });
    }

    private List<Map<String, Object>> nodes(String json) {
        if (StringUtils.isBlank(json)) {
            return List.of();
        }
        return JacksonUtil.toList(json,
                new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {
                });
    }
}
