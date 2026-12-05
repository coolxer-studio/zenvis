package com.coolxer.service.workorder;

import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.WorkOrderTemplate;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateVersionRepository;
import com.coolxer.utils.JacksonUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 平台内置通用工单流程模板。只补充缺失编码，不覆盖用户已有模板。
 */
@Slf4j
@Service
public class WorkOrderTemplateInitializer {

    private static final String CATEGORY = "通用流程";
    private static final String PRIORITIES = "[\"CRITICAL\",\"HIGH\",\"MEDIUM\",\"LOW\"]";
    private static final String EMPTY_VISIBLE_USERS = "[]";

    private final WorkOrderTemplateRepository templateRepository;
    private final WorkOrderTemplateVersionRepository versionRepository;

    public WorkOrderTemplateInitializer(WorkOrderTemplateRepository templateRepository,
                                        WorkOrderTemplateVersionRepository versionRepository) {
        this.templateRepository = templateRepository;
        this.versionRepository = versionRepository;
    }

    @Transactional
    public void ensureDefaults() {
        for (Seed seed : seeds()) {
            if (templateRepository.findByCode(seed.code()).isPresent()) {
                continue;
            }
            WorkOrderTemplate template = templateRepository.save(new WorkOrderTemplate()
                    .setCode(seed.code())
                    .setName(seed.name())
                    .setCategory(seed.category())
                    .setDescription(seed.description())
                    .setStatus(WorkOrderEnums.TemplateStatus.ENABLED));
            WorkOrderTemplateVersion version = new WorkOrderTemplateVersion()
                    .setTemplateId(template.getId())
                    .setVersion(1)
                    .setStatus(WorkOrderEnums.VersionStatus.PUBLISHED)
                    .setName(seed.name())
                    .setCategory(seed.category())
                    .setDescription(seed.description())
                    .setPriorityOptions(PRIORITIES)
                    .setDefaultPriority("MEDIUM")
                    .setSlaHours(seed.slaHours())
                    .setFormSchema(seed.formSchema())
                    .setWorkflowNodes(seed.workflowNodes())
                    .setNotificationEvents(notificationEvents())
                    .setVisibleUserIds(EMPTY_VISIBLE_USERS)
                    .setDefaultObserverUserIds(EMPTY_VISIBLE_USERS)
                    .setPublishedAt(new Date());
            version = versionRepository.save(version);
            template.setPublishedVersionId(version.getId());
            template.setDraftVersionId(null);
            templateRepository.save(template);
            log.info("已初始化通用工单模板: {} ({})", seed.name(), seed.code());
        }
    }

    private List<Seed> seeds() {
        return List.of(
                new Seed(
                        "general-approval",
                        "通用审批",
                        "适用于请假、报销、权限开通等单节点审批事项。",
                        24,
                        formJson(List.of(
                                textarea("reason", "申请事由", true, 4000),
                                textarea("detail", "补充说明", false, 2000),
                                date("expected_date", "期望完成日期", false))),
                        workflowJson(List.of(
                                node("approve", "审批", WorkOrderEnums.NodeType.APPROVAL,
                                        true, "SELF", true, "")))),
                new Seed(
                        "general-process",
                        "通用处理",
                        "适用于服务请求、故障处理、任务分派等无需审批的处理事项。",
                        48,
                        formJson(List.of(
                                textarea("description", "问题描述", true, 4000),
                                text("contact", "联系方式", false, 100),
                                date("expected_date", "期望完成日期", false))),
                        workflowJson(List.of(
                                node("handle", "处理", WorkOrderEnums.NodeType.PROCESS,
                                        false, "SELF", true, processResultSchema())))),
                new Seed(
                        "general-approval-process-review",
                        "通用审批处理复核",
                        "适用于变更、整改、服务升级等需要审批、处理和复核的完整事项。",
                        72,
                        formJson(List.of(
                                select("category", "事项类型", true, List.of(
                                        option("变更", "CHANGE"),
                                        option("整改", "RECTIFY"),
                                        option("服务升级", "UPGRADE"),
                                        option("其他", "OTHER"))),
                                textarea("description", "事项说明", true, 4000),
                                radios("impact", "影响范围", true, List.of(
                                        option("单人", "SINGLE"),
                                        option("部门", "DEPT"),
                                        option("全公司", "ALL"))),
                                date("expected_date", "期望完成日期", false))),
                        workflowJson(List.of(
                                node("approve", "审批", WorkOrderEnums.NodeType.APPROVAL,
                                        true, "SELF", true, ""),
                                node("handle", "处理", WorkOrderEnums.NodeType.PROCESS,
                                        false, "PREVIOUS", true, processResultSchema()),
                                node("review", "复核", WorkOrderEnums.NodeType.REVIEW,
                                        true, "PREVIOUS", true, "")))));
    }

    private String formJson(List<Map<String, Object>> body) {
        return JacksonUtil.toJson(body);
    }

    private String workflowJson(List<Map<String, Object>> nodes) {
        return JacksonUtil.toJson(nodes);
    }

    private String processResultSchema() {
        return JacksonUtil.toJson(List.of(
                select("result", "处理结果", true, List.of(
                        option("已解决", "RESOLVED"),
                        option("未解决", "UNRESOLVED"))),
                textarea("note", "处理说明", true, 2000)));
    }

    private Map<String, Object> node(String nodeKey,
                                     String nodeName,
                                     WorkOrderEnums.NodeType nodeType,
                                     boolean allowReject,
                                     String returnTarget,
                                     boolean requireComment,
                                     String resultSchema) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("nodeKey", nodeKey);
        node.put("nodeName", nodeName);
        node.put("nodeType", nodeType.name());
        node.put("assigneeType", WorkOrderEnums.AssigneeType.RUNTIME.name());
        node.put("fixedUserIds", List.of());
        node.put("returnTarget", returnTarget);
        node.put("allowReject", allowReject);
        node.put("requireComment", requireComment);
        node.put("resultSchema", resultSchema);
        return node;
    }

    private Map<String, Object> select(String name,
                                       String label,
                                       boolean required,
                                       List<Map<String, Object>> options) {
        Map<String, Object> field = field("select", name, label, required);
        field.put("options", options);
        return field;
    }

    private Map<String, Object> radios(String name,
                                       String label,
                                       boolean required,
                                       List<Map<String, Object>> options) {
        Map<String, Object> field = field("radios", name, label, required);
        field.put("options", options);
        return field;
    }

    private Map<String, Object> text(String name, String label, boolean required, int maxLength) {
        Map<String, Object> field = field("input-text", name, label, required);
        field.put("maxLength", maxLength);
        return field;
    }

    private Map<String, Object> textarea(String name,
                                         String label,
                                         boolean required,
                                         int maxLength) {
        Map<String, Object> field = field("textarea", name, label, required);
        field.put("maxLength", maxLength);
        return field;
    }

    private Map<String, Object> date(String name, String label, boolean required) {
        return field("input-date", name, label, required);
    }

    private Map<String, Object> field(String type, String name, String label, boolean required) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("type", type);
        field.put("name", name);
        field.put("label", label);
        field.put("required", required);
        return field;
    }

    private Map<String, Object> option(String label, String value) {
        Map<String, Object> option = new LinkedHashMap<>();
        option.put("label", label);
        option.put("value", value);
        return option;
    }

    private String notificationEvents() {
        List<Map<String, Object>> events = new ArrayList<>();
        for (WorkOrderEnums.EventType eventType : WorkOrderEnums.EventType.values()) {
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("eventType", eventType.name());
            event.put("enabled", false);
            event.put("titleTemplate", titleTemplate(eventType));
            event.put("contentTemplate", contentTemplate(eventType));
            event.put("linkTemplate", WorkOrderConstants.DEFAULT_DETAIL_LINK);
            events.add(event);
        }
        return JacksonUtil.toJson(events);
    }

    private String titleTemplate(WorkOrderEnums.EventType eventType) {
        return switch (eventType) {
            case SUBMITTED -> "工单已提交：{title}";
            case TASK_ASSIGNED -> "待处理工单：{title}";
            case APPROVED -> "工单审批通过：{title}";
            case RETURNED -> "工单被退回：{title}";
            case REJECTED -> "工单被拒绝：{title}";
            case COMPLETED -> "工单已完成：{title}";
            case CANCELLED -> "工单已取消：{title}";
        };
    }

    private String contentTemplate(WorkOrderEnums.EventType eventType) {
        return switch (eventType) {
            case SUBMITTED ->
                    "工单 {ticket_no} 已提交，申请人 {applicant_name}，优先级 {priority_label}";
            case TASK_ASSIGNED ->
                    "工单 {ticket_no} 已到达 {node_name}，办理人：{assignee_names}";
            case APPROVED ->
                    "工单 {ticket_no} 已由 {operator_name} 审批通过";
            case RETURNED ->
                    "工单 {ticket_no} 被 {operator_name} 退回，意见：{comment}";
            case REJECTED ->
                    "工单 {ticket_no} 被 {operator_name} 拒绝，意见：{comment}";
            case COMPLETED ->
                    "工单 {ticket_no} 已完成，申请人：{applicant_name}";
            case CANCELLED ->
                    "工单 {ticket_no} 已由 {operator_name} 取消";
        };
    }

    private record Seed(String code,
                        String name,
                        String description,
                        int slaHours,
                        String formSchema,
                        String workflowNodes) {

        private String category() {
            return CATEGORY;
        }
    }
}
