package com.coolxer.controller.system;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.service.dih.mcp.McpToolApproval;
import com.coolxer.service.workorder.WorkOrderAccessService;
import com.coolxer.service.workorder.WorkOrderService;
import com.coolxer.service.workorder.WorkOrderSupport;
import com.coolxer.service.workorder.WorkOrderTemplateService;
import com.coolxer.service.workorder.WorkOrderUserDirectory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.coolxer.commons.enums.McpApprovalPolicy.ALLOW;
import static com.coolxer.commons.enums.McpApprovalPolicy.ASK;
import static com.coolxer.commons.enums.McpToolRiskLevel.HIGH;
import static com.coolxer.commons.enums.McpToolRiskLevel.LOW;

/**
 * MCP 工单工具。共享 Token 不携带登录用户身份，用户 ID 必须由调用方显式传入。
 */
@Service
public class WorkOrderMcpTool {

    private final WorkOrderService workOrderService;
    private final WorkOrderTemplateService templateService;
    private final WorkOrderAccessService accessService;
    private final WorkOrderUserDirectory userDirectory;

    public WorkOrderMcpTool(WorkOrderService workOrderService,
                            WorkOrderTemplateService templateService,
                            WorkOrderAccessService accessService,
                            WorkOrderUserDirectory userDirectory) {
        this.workOrderService = workOrderService;
        this.templateService = templateService;
        this.accessService = accessService;
        this.userDirectory = userDirectory;
    }

    @McpToolApproval(value = ASK, risk = HIGH)
    @Tool(name = "work_order_create",
            description = "创建并提交工单。必须显式传入 applicant_user_id；按模板编码或模板ID选择已发布模板")
    public Map<String, Object> create(
            @ToolParam(description = "申请人用户ID，必填且必须是有效用户")
            Integer applicant_user_id,
            @ToolParam(description = "模板ID；与 template_code 二选一")
            Integer template_id,
            @ToolParam(description = "模板编码；与 template_id 二选一")
            String template_code,
            @ToolParam(description = "工单标题，必填")
            String title,
            @ToolParam(description = "优先级：CRITICAL/HIGH/MEDIUM/LOW，默认使用模板默认值")
            String priority,
            @ToolParam(description = "业务表单字段，键值对象")
            Map<String, Object> form_data,
            @ToolParam(description = "运行时节点办理人用户ID列表；会应用到所有运行时选择办理人的节点")
            List<Integer> assignee_ids,
            @ToolParam(description = "按节点编码指定办理人，例如 {\"process\":[1,2]}；优先于 assignee_ids")
            Map<String, List<Integer>> assignee_selections,
            @ToolParam(description = "默认观察人用户ID列表")
            List<Integer> observer_user_ids,
            @ToolParam(description = "幂等键；同一键重复提交相同请求返回原工单")
            String idempotency_key,
            @ToolParam(description = "外部来源标识")
            String external_ref) {
        User applicant = userDirectory.require(applicant_user_id);
        Integer resolvedTemplateId = resolveTemplateId(template_id, template_code);
        WorkOrderTemplateVersion version = templateService.requirePublishedForUser(
                resolvedTemplateId, applicant, accessService);

        WorkOrderRequest.Create request = new WorkOrderRequest.Create();
        request.setTemplateId(resolvedTemplateId);
        request.setTitle(StringUtils.trimToEmpty(title));
        request.setPriority(priority);
        request.setFormData(form_data == null ? new LinkedHashMap<>() : form_data);
        request.setObserverUserIds(observer_user_ids == null ? List.of() : observer_user_ids);
        request.setExternalRef(external_ref);
        request.setAssigneeSelections(assigneeSelections(
                version, assignee_selections, assignee_ids));
        String key = StringUtils.defaultIfBlank(idempotency_key,
                "mcp-" + UUID.randomUUID());
        Map<String, Object> hashSource = new LinkedHashMap<>();
        hashSource.put("applicant_user_id", applicant.getId());
        hashSource.put("template_id", resolvedTemplateId);
        hashSource.put("title", request.getTitle());
        hashSource.put("priority", priority);
        hashSource.put("form_data", request.getFormData());
        hashSource.put("assignee_selections", request.getAssigneeSelections());
        hashSource.put("observer_user_ids", request.getObserverUserIds());
        hashSource.put("external_ref", request.getExternalRef());
        WorkOrderViews.CreateResult result = workOrderService.createIdempotent(
                applicant, request, WorkOrderEnums.Origin.MCP, null,
                "MCP", key, hashSource, true);
        return creationResult(result);
    }

    @McpToolApproval(value = ALLOW, risk = LOW)
    @Tool(name = "work_order_get",
            description = "按工单ID或工单号查询工单详情。必须显式传入 requester_user_id，服务端按该用户校验可见性")
    public Map<String, Object> get(
            @ToolParam(description = "查询人用户ID，必填且必须是有效用户")
            Integer requester_user_id,
            @ToolParam(description = "工单ID；与 ticket_no 二选一")
            Integer ticket_id,
            @ToolParam(description = "工单号；与 ticket_id 二选一")
            String ticket_no) {
        User requester = userDirectory.require(requester_user_id);
        WorkOrder ticket = findTicket(ticket_id, ticket_no);
        WorkOrderViews.Detail detail = workOrderService.detail(requester, ticket.getId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ticket", detail.getTicket());
        result.put("form_data", detail.getFormData());
        result.put("current_task", detail.getCurrentTask());
        result.put("available_actions", detail.getAvailableActions());
        result.put("tasks", detail.getTasks());
        result.put("actions", detail.getActions());
        return result;
    }

    @McpToolApproval(value = ALLOW, risk = LOW)
    @Tool(name = "work_order_list",
            description = "分页查询工单。必须显式传入 requester_user_id；scope 支持 TODO/APPLIED/INVOLVED/OBSERVED/ALL，默认 INVOLVED；ALL 表示查询人可见范围")
    public PageRowsVo<WorkOrderViews.ListItem> list(
            @ToolParam(description = "查询人用户ID，必填且必须是有效用户")
            Integer requester_user_id,
            @ToolParam(description = "查询范围：TODO/APPLIED/INVOLVED/OBSERVED/ALL，默认 INVOLVED；ALL 表示查询人可见范围")
            String scope,
            @ToolParam(description = "工单状态：DRAFT/PENDING/PROCESSING/COMPLETED/REJECTED/CANCELLED")
            String status,
            @ToolParam(description = "关键词，匹配标题或工单号")
            String keyword,
            @ToolParam(description = "页码，默认1")
            Integer page,
            @ToolParam(description = "每页条数，默认20，最大100")
            Integer per_page) {
        User requester = userDirectory.require(requester_user_id);
        WorkOrderRequest.Search search = new WorkOrderRequest.Search();
        search.setScope(StringUtils.defaultIfBlank(scope, "INVOLVED"));
        search.setKeyword(keyword);
        search.setPage(page == null ? 1 : Math.max(1, page));
        search.setPerPage(per_page == null ? 20 : Math.max(1, Math.min(per_page, 100)));
        if (StringUtils.isNotBlank(status)) {
            try {
                search.setStatus(WorkOrderEnums.Status.valueOf(status.trim().toUpperCase()));
            } catch (IllegalArgumentException e) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "不支持的工单状态：" + status);
            }
        }
        return workOrderService.list(requester, search);
    }

    @McpToolApproval(value = ASK, risk = HIGH)
    @Tool(name = "ticket_submit",
            description = "BTW 兼容工单提交工具。必须显式传入 applicant_user_id，字段与 BTW ticket_submit 保持一致")
    public WorkOrderViews.CompatResult submit(
            @ToolParam(description = "申请人用户ID，必填且必须是有效用户")
            Integer applicant_user_id,
            @ToolParam(description = "幂等键，必填；相同键相同请求返回原工单")
            String idempotency_key,
            @ToolParam(description = "分析任务标识")
            String analysis_id,
            @ToolParam(description = "分析状态")
            String analysis_status,
            @ToolParam(description = "输入模式")
            String input_mode,
            @ToolParam(description = "分析窗口开始时间")
            String window_start,
            @ToolParam(description = "分析窗口结束时间")
            String window_end,
            @ToolParam(description = "工单标题，必填")
            String title,
            @ToolParam(description = "提交原因")
            String submission_reason,
            @ToolParam(description = "风险等级")
            String risk_level,
            @ToolParam(description = "置信度")
            Integer confidence,
            @ToolParam(description = "单点风险分")
            Integer single_point_score,
            @ToolParam(description = "关联风险分")
            Integer association_score,
            @ToolParam(description = "综合风险分")
            Integer comprehensive_score,
            @ToolParam(description = "分析摘要")
            String summary,
            @ToolParam(description = "关键发现列表")
            List<String> key_findings,
            @ToolParam(description = "证据引用列表")
            List<String> evidence_refs,
            @ToolParam(description = "处置建议列表")
            List<String> recommendations,
            @ToolParam(description = "关联事件引用列表")
            List<Map<String, Object>> event_refs,
            @ToolParam(description = "覆盖范围对象")
            Map<String, Object> coverage,
            @ToolParam(description = "外部来源标识")
            String external_ref) {
        if (StringUtils.isBlank(idempotency_key)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "幂等键不能为空");
        }
        WorkOrderRequest.CompatBtw request = new WorkOrderRequest.CompatBtw();
        request.setApplicantUserId(userDirectory.require(applicant_user_id).getId());
        request.setIdempotencyKey(idempotency_key);
        request.setAnalysisId(analysis_id);
        request.setAnalysisStatus(analysis_status);
        request.setInputMode(input_mode);
        request.setWindowStart(window_start);
        request.setWindowEnd(window_end);
        request.setTitle(title);
        request.setSubmissionReason(submission_reason);
        request.setRiskLevel(risk_level);
        request.setConfidence(confidence);
        request.setSinglePointScore(single_point_score);
        request.setAssociationScore(association_score);
        request.setComprehensiveScore(comprehensive_score);
        request.setSummary(summary);
        request.setKeyFindings(key_findings == null ? List.of() : key_findings);
        request.setEvidenceRefs(evidence_refs == null ? List.of() : evidence_refs);
        request.setRecommendations(recommendations == null ? List.of() : recommendations);
        request.setEventRefs(event_refs == null ? List.of() : event_refs);
        request.setCoverage(coverage == null ? new LinkedHashMap<>() : coverage);
        request.setExternalRef(external_ref);
        return workOrderService.compatResult(
                workOrderService.createBtw(request), WorkOrderEnums.CompatSource.BTW);
    }

    private Integer resolveTemplateId(Integer templateId, String templateCode) {
        if (templateId != null) {
            return templateId;
        }
        Integer resolved = templateService.resolvePublishedTemplateId(templateCode);
        if (resolved == null) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(),
                    "必须提供 template_id 或 template_code");
        }
        return resolved;
    }

    private Map<String, List<Integer>> assigneeSelections(WorkOrderTemplateVersion version,
                                                         Map<String, List<Integer>> explicit,
                                                         List<Integer> assigneeIds) {
        if (explicit != null && !explicit.isEmpty()) {
            return explicit;
        }
        Map<String, List<Integer>> result = new LinkedHashMap<>();
        List<Integer> ids = assigneeIds == null
                ? List.of() : assigneeIds.stream().filter(id -> id != null && id > 0).distinct().toList();
        if (ids.isEmpty()) {
            return result;
        }
        for (Map<String, Object> node : WorkOrderSupport.maps(version.getWorkflowNodes())) {
            if (WorkOrderEnums.AssigneeType.RUNTIME.name()
                    .equals(String.valueOf(node.get("assigneeType")))) {
                result.put(String.valueOf(node.get("nodeKey")), ids);
            }
        }
        return result;
    }

    private WorkOrder findTicket(Integer ticketId, String ticketNo) {
        if (ticketId != null) {
            return workOrderService.requireTicket(ticketId);
        }
        if (StringUtils.isNotBlank(ticketNo)) {
            return workOrderService.requireTicketByCode(ticketNo.trim());
        }
        throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(),
                "必须提供 ticket_id 或 ticket_no");
    }

    private Map<String, Object> creationResult(WorkOrderViews.CreateResult result) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("created", result.isCreated());
        value.put("ticket_id", result.getTicket().getTicket().getId());
        value.put("ticket_no", result.getTicket().getTicket().getCode());
        value.put("status", result.getTicket().getTicket().getStatus());
        value.put("status_label", result.getTicket().getTicket().getStatusLabel());
        value.put("title", result.getTicket().getTicket().getTitle());
        value.put("current_node_name", result.getTicket().getTicket().getCurrentNodeName());
        return value;
    }
}
