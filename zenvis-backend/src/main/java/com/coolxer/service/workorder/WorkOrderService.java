package com.coolxer.service.workorder;

import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderAction;
import com.coolxer.dao.mysql.entity.WorkOrderAttachment;
import com.coolxer.dao.mysql.entity.WorkOrderIdempotency;
import com.coolxer.dao.mysql.entity.WorkOrderParticipant;
import com.coolxer.dao.mysql.entity.WorkOrderTask;
import com.coolxer.dao.mysql.entity.WorkOrderTemplate;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.dao.mysql.repository.WorkOrderActionRepository;
import com.coolxer.dao.mysql.repository.WorkOrderAttachmentRepository;
import com.coolxer.dao.mysql.repository.WorkOrderIdempotencyRepository;
import com.coolxer.dao.mysql.repository.WorkOrderParticipantRepository;
import com.coolxer.dao.mysql.repository.WorkOrderRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTaskRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateVersionRepository;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.utils.JacksonUtil;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 工单实例、流程与查询服务。
 */
@Service
public class WorkOrderService {

    private final WorkOrderRepository workOrderRepository;
    private final WorkOrderTaskRepository taskRepository;
    private final WorkOrderParticipantRepository participantRepository;
    private final WorkOrderActionRepository actionRepository;
    private final WorkOrderAttachmentRepository attachmentRepository;
    private final WorkOrderIdempotencyRepository idempotencyRepository;
    private final WorkOrderTemplateRepository templateRepository;
    private final WorkOrderTemplateVersionRepository versionRepository;
    private final WorkOrderTemplateService templateService;
    private final WorkOrderAccessService accessService;
    private final WorkOrderUserDirectory userDirectory;
    private final WorkOrderSchemaService schemaService;
    private final WorkOrderNotificationService notificationService;

    @Value("${app.work-order.attachment.max-count:20}")
    private int maxAttachmentCount;

    public WorkOrderService(WorkOrderRepository workOrderRepository,
                            WorkOrderTaskRepository taskRepository,
                            WorkOrderParticipantRepository participantRepository,
                            WorkOrderActionRepository actionRepository,
                            WorkOrderAttachmentRepository attachmentRepository,
                            WorkOrderIdempotencyRepository idempotencyRepository,
                            WorkOrderTemplateRepository templateRepository,
                            WorkOrderTemplateVersionRepository versionRepository,
                            WorkOrderTemplateService templateService,
                            WorkOrderAccessService accessService,
                            WorkOrderUserDirectory userDirectory,
                            WorkOrderSchemaService schemaService,
                            WorkOrderNotificationService notificationService) {
        this.workOrderRepository = workOrderRepository;
        this.taskRepository = taskRepository;
        this.participantRepository = participantRepository;
        this.actionRepository = actionRepository;
        this.attachmentRepository = attachmentRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.templateRepository = templateRepository;
        this.versionRepository = versionRepository;
        this.templateService = templateService;
        this.accessService = accessService;
        this.userDirectory = userDirectory;
        this.schemaService = schemaService;
        this.notificationService = notificationService;
    }

    @Transactional
    public WorkOrderViews.Detail create(User user, WorkOrderRequest.Create request) {
        accessService.requireCreate(user);
        boolean submitAfterCreate = Boolean.TRUE.equals(request.getSubmitAfterCreate());
        WorkOrderViews.Detail detail = doCreate(user, request,
                WorkOrderEnums.Origin.WEB, null, submitAfterCreate);
        if (submitAfterCreate) {
            WorkOrderRequest.Submit submitRequest = new WorkOrderRequest.Submit();
            submitRequest.setAttachmentIds(request.getAttachmentIds());
            detail = submit(user, detail.getTicket().getId(), submitRequest);
        }
        return detail;
    }

    @Transactional
    public WorkOrderViews.CreateResult createIdempotent(User user,
                                                        WorkOrderRequest.Create request,
                                                        WorkOrderEnums.Origin origin,
                                                        WorkOrderEnums.CompatSource compatSource,
                                                        String scope,
                                                        String idempotencyKey,
                                                        Object hashSource,
                                                        boolean autoSubmit) {
        if (StringUtils.isBlank(idempotencyKey)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "幂等键不能为空");
        }
        String key = idempotencyKey.trim();
        if (key.length() > WorkOrderConstants.MAX_IDEMPOTENCY_KEY) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "幂等键不能超过128个字符");
        }
        String scopeValue = StringUtils.defaultIfBlank(scope, "MCP");
        String hash = hash(hashSource);
        WorkOrderIdempotency existing = idempotencyRepository
                .findByScopeAndIdempotencyKey(scopeValue, key)
                .orElse(null);
        if (existing != null) {
            if (!Objects.equals(existing.getRequestHash(), hash)) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "IDEMPOTENCY_CONFLICT");
            }
            WorkOrder ticket = requireTicket(existing.getWorkOrderId());
            return new WorkOrderViews.CreateResult(false, detail(user, ticket.getId()));
        }
        WorkOrderViews.Detail detail = doCreate(user, request, origin, compatSource, autoSubmit);
        if (autoSubmit) {
            WorkOrderRequest.Submit submitRequest = new WorkOrderRequest.Submit();
            submitRequest.setAttachmentIds(request.getAttachmentIds());
            detail = submit(user, detail.getTicket().getId(), submitRequest);
        }
        WorkOrderIdempotency record = new WorkOrderIdempotency()
                .setScope(scopeValue)
                .setIdempotencyKey(key)
                .setRequestHash(hash)
                .setWorkOrderId(detail.getTicket().getId());
        idempotencyRepository.save(record);
        return new WorkOrderViews.CreateResult(true, detail);
    }

    @Transactional
    public WorkOrderViews.CreateResult createOneSoc(WorkOrderRequest.CompatOneSoc request) {
        User applicant = userDirectory.require(request.getApplicantUserId());
        WorkOrderTemplateVersion version = resolveCompatVersion(
                WorkOrderEnums.CompatSource.ONESOC, request.getTemplateCode());
        Map<String, List<Integer>> selections = firstRuntimeSelections(
                version, request.getAssigneeId());
        Map<String, Object> formData = new LinkedHashMap<>();
        formData.put("description", request.getDescription());
        formData.put("category", request.getCategory());
        WorkOrderRequest.Create create = new WorkOrderRequest.Create();
        create.setTemplateId(version.getTemplateId());
        create.setTitle(request.getTitle());
        create.setPriority(StringUtils.defaultIfBlank(request.getPriority(), "MEDIUM"));
        create.setSource(StringUtils.defaultIfBlank(request.getSource(), "OneSOC"));
        create.setExternalRef(request.getExternalRef());
        create.setDueAt(parseTime(request.getDueAt()));
        create.setFormData(formData);
        create.setAssigneeSelections(selections);
        return createIdempotent(applicant, create, WorkOrderEnums.Origin.COMPAT,
                WorkOrderEnums.CompatSource.ONESOC, "COMPAT_ONESOC",
                request.getIdempotencyKey(), request, true);
    }

    @Transactional
    public WorkOrderViews.CreateResult createBtw(WorkOrderRequest.CompatBtw request) {
        User applicant = userDirectory.require(request.getApplicantUserId());
        WorkOrderTemplateVersion version = resolveCompatVersion(
                WorkOrderEnums.CompatSource.BTW, request.getTemplateCode());
        Map<String, List<Integer>> selections = firstRuntimeSelections(version, null);
        Map<String, Object> formData = new LinkedHashMap<>();
        formData.put("analysis_id", request.getAnalysisId());
        formData.put("analysis_status", request.getAnalysisStatus());
        formData.put("input_mode", request.getInputMode());
        formData.put("window_start", request.getWindowStart());
        formData.put("window_end", request.getWindowEnd());
        formData.put("submission_reason", request.getSubmissionReason());
        formData.put("risk_level", request.getRiskLevel());
        formData.put("confidence", request.getConfidence());
        formData.put("single_point_score", request.getSinglePointScore());
        formData.put("association_score", request.getAssociationScore());
        formData.put("comprehensive_score", request.getComprehensiveScore());
        formData.put("summary", request.getSummary());
        formData.put("event_refs", request.getEventRefs());
        formData.put("key_findings", request.getKeyFindings());
        formData.put("evidence_refs", request.getEvidenceRefs());
        formData.put("recommendations", request.getRecommendations());
        formData.put("coverage", request.getCoverage());
        WorkOrderRequest.Create create = new WorkOrderRequest.Create();
        create.setTemplateId(version.getTemplateId());
        create.setTitle(request.getTitle());
        create.setPriority(StringUtils.defaultIfBlank(request.getRiskLevel(), "MEDIUM"));
        create.setSource("BTW");
        create.setExternalRef(StringUtils.defaultIfBlank(request.getExternalRef(),
                request.getAnalysisId()));
        create.setFormData(formData);
        create.setAssigneeSelections(selections);
        return createIdempotent(applicant, create, WorkOrderEnums.Origin.COMPAT,
                WorkOrderEnums.CompatSource.BTW, "COMPAT_BTW",
                request.getIdempotencyKey(), request, true);
    }

    public WorkOrderViews.CompatResult compatResult(WorkOrderViews.CreateResult result,
                                                    WorkOrderEnums.CompatSource source) {
        WorkOrderViews.CompatResult compat = new WorkOrderViews.CompatResult();
        compat.setCreated(result.isCreated());
        compat.setId(result.getTicket().getTicket().getId());
        compat.setTicketNo(result.getTicket().getTicket().getCode());
        compat.setStatus(result.getTicket().getTicket().getStatus().name());
        compat.setLegacyStatus(legacyStatus(result.getTicket().getTicket(), source));
        return compat;
    }

    @Transactional
    public WorkOrderViews.Detail update(User user, Integer id, WorkOrderRequest.Create request) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        if (ticket.getStatus() != WorkOrderEnums.Status.DRAFT) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "只有草稿工单可以编辑");
        }
        requireDraftEditor(ticket, user);
        WorkOrderTemplateVersion version = versionRepository.findById(ticket.getTemplateVersionId())
                .orElseThrow(() -> new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "工单模板版本不存在"));
        applyRequest(ticket, version, request, false);
        updateObservers(ticket, request.getObserverUserIds());
        workOrderRepository.save(ticket);
        return detail(user, id);
    }

    @Transactional
    public WorkOrderViews.Detail submit(User user, Integer id, WorkOrderRequest.Submit request) {
        WorkOrder ticket = requireTicket(id);
        if (ticket.getStatus() != WorkOrderEnums.Status.DRAFT) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "只有草稿工单可以提交");
        }
        if (!ticket.getApplicantId().equals(user.getId())) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        WorkOrderTemplateVersion version = versionRepository.findById(ticket.getTemplateVersionId())
                .orElseThrow(() -> new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "工单模板版本不存在"));
        Map<String, Object> formData = WorkOrderSupport.map(ticket.getFormData());
        schemaService.validateRequired(snapshotString(ticket, "formSchema"), formData);
        Map<String, List<Integer>> selections = new LinkedHashMap<>(
                WorkOrderSupport.assigneeSelections(ticket.getAssigneeSelections()));
        if (request != null && request.getAssigneeSelections() != null) {
            selections.putAll(request.getAssigneeSelections());
        }
        validateRuntimeAssignees(version, selections);
        ticket.setAssigneeSelections(JacksonUtil.toJson(selections));
        Date dueAt = request != null && request.getDueAt() != null
                ? request.getDueAt() : ticket.getDueAt();
        if (dueAt == null && version.getSlaHours() != null && version.getSlaHours() > 0) {
            dueAt = new Date(System.currentTimeMillis() + version.getSlaHours() * 3600_000L);
        }
        if (dueAt != null && dueAt.before(new Date())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "截止时间必须晚于当前时间");
        }
        ticket.setDueAt(dueAt);
        ticket.setSubmittedAt(new Date());
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        WorkOrderTask task = activateNode(ticket, 0, 1);
        workOrderRepository.saveAndFlush(ticket);
        WorkOrderAction submitAction = action(ticket, null, WorkOrderEnums.ActionType.SUBMIT,
                WorkOrderEnums.Status.DRAFT, WorkOrderEnums.Status.PENDING,
                user, request == null ? null : request.getComment(), null, null);
        bindAttachments(ticket.getId(), submitAction, user,
                request == null ? List.of() : request.getAttachmentIds());
        actionRepository.flush();
        notificationService.notifyEvent(ticket, task, WorkOrderEnums.EventType.SUBMITTED,
                user, request == null ? null : request.getComment());
        notificationService.notifyEvent(ticket, task, WorkOrderEnums.EventType.TASK_ASSIGNED,
                user, null);
        return detail(user, id);
    }

    @Transactional
    public WorkOrderViews.Detail action(User user, Integer id, WorkOrderRequest.Action request) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        if (request.getAction() != WorkOrderEnums.ActionType.COMMENT
                && request.getAttachmentIds() != null
                && !request.getAttachmentIds().isEmpty()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "只有评论动作可以上传附件");
        }
        if (request.getAction() == WorkOrderEnums.ActionType.CANCEL) {
            WorkOrderRequest.Cancel cancel = new WorkOrderRequest.Cancel();
            cancel.setComment(request.getComment());
            cancel.setExpectedVersion(request.getExpectedVersion());
            return cancel(user, id, cancel);
        }
        if (isTerminal(ticket.getStatus())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单已结束，不能继续办理");
        }
        checkVersion(ticket, request.getExpectedVersion());
        WorkOrderTask task = ticket.getCurrentTaskId() == null
                ? null : taskRepository.findById(ticket.getCurrentTaskId()).orElse(null);
        if (task == null) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单当前没有可办理任务");
        }
        if (request.getResultData() != null
                && request.getResultData().toString().getBytes(StandardCharsets.UTF_8).length
                > WorkOrderConstants.MAX_RESULT_DATA_BYTES) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "办理结果数据过大");
        }
        boolean assignee = isAssignee(task.getId(), user.getId());
        WorkOrderEnums.Status from = ticket.getStatus();
        switch (request.getAction()) {
            case START -> start(ticket, task, user, request);
            case APPROVE -> approve(ticket, task, user, request, assignee);
            case COMPLETE -> complete(ticket, task, user, request, assignee);
            case RETURN -> returned(ticket, task, user, request, assignee);
            case REJECT -> reject(ticket, task, user, request, assignee);
            case TRANSFER -> transfer(ticket, task, user, request, assignee);
            case COMMENT -> {
                if (!accessService.canComment(ticket, user)) {
                    throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
                }
                WorkOrderAction commentAction = action(ticket, task,
                        WorkOrderEnums.ActionType.COMMENT, from, from,
                        user, request.getComment(), null, null);
                bindAttachments(ticket.getId(), commentAction, user,
                        request.getAttachmentIds());
            }
            default -> throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "不支持的工单动作");
        }
        workOrderRepository.saveAndFlush(ticket);
        return detail(user, id);
    }

    @Transactional
    public WorkOrderViews.Detail cancel(User user, Integer id, WorkOrderRequest.Cancel request) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        accessService.requireCancel(ticket, user);
        if (isTerminal(ticket.getStatus())) {
            return detail(user, id);
        }
        WorkOrderTask current = ticket.getCurrentTaskId() == null
                ? null : taskRepository.findById(ticket.getCurrentTaskId()).orElse(null);
        checkVersion(ticket, request.getExpectedVersion());
        WorkOrderTask task = current;
        WorkOrderEnums.Status from = ticket.getStatus();
        if (task != null) {
            task.setStatus(WorkOrderEnums.TaskStatus.CANCELLED);
            task.setDecision(WorkOrderEnums.Decision.CANCEL);
            task.setComment(request.getComment());
            task.setCompletedAt(new Date());
            taskRepository.save(task);
            deactivateTaskAssignees(task.getId());
        }
        ticket.setStatus(WorkOrderEnums.Status.CANCELLED);
        ticket.setCancelledAt(new Date());
        workOrderRepository.saveAndFlush(ticket);
        action(ticket, task, WorkOrderEnums.ActionType.CANCEL, from,
                WorkOrderEnums.Status.CANCELLED, user, request.getComment(), null, null);
        notificationService.notifyEvent(ticket, task, WorkOrderEnums.EventType.CANCELLED,
                user, request.getComment());
        return detail(user, id);
    }

    public PageRowsVo<WorkOrderViews.ListItem> list(User user, WorkOrderRequest.Search search) {
        Specification<WorkOrder> spec = specification(user, search);
        int page = Math.max(1, search.getPage());
        int perPage = Math.max(1, search.getPerPage());
        Page<WorkOrder> result = workOrderRepository.findAll(spec,
                PageRequest.of(page - 1, perPage, Sort.by(Sort.Direction.DESC, "updateTime")));
        List<WorkOrder> tickets = result.getContent();
        boolean superAdmin = accessService.isSuperAdmin(user);
        boolean manage = accessService.canManage(user);
        Map<Integer, WorkOrderTask> currentTasks = currentTasks(tickets);
        Set<Integer> assignedTaskIds = assignedTaskIds(currentTasks, user, manage);
        return new PageRowsVo<>(tickets.stream()
                .map(ticket -> listItem(ticket, user, superAdmin, manage,
                        currentTasks, assignedTaskIds))
                .toList(), result.getTotalElements());
    }

    public WorkOrderViews.Statistics statistics(User user) {
        WorkOrderViews.Statistics statistics = new WorkOrderViews.Statistics();
        Specification<WorkOrder> visible = visibleSpecification(user);
        Specification<WorkOrder> applied = appliedSpecification(user);
        statistics.setDraft(workOrderRepository.count(applied.and(status(WorkOrderEnums.Status.DRAFT))));
        statistics.setPending(workOrderRepository.count(visible.and(status(WorkOrderEnums.Status.PENDING))));
        statistics.setProcessing(workOrderRepository.count(visible.and(status(WorkOrderEnums.Status.PROCESSING))));
        statistics.setCompleted(workOrderRepository.count(visible.and(status(WorkOrderEnums.Status.COMPLETED))));
        statistics.setRejected(workOrderRepository.count(visible.and(status(WorkOrderEnums.Status.REJECTED))));
        statistics.setCancelled(workOrderRepository.count(visible.and(status(WorkOrderEnums.Status.CANCELLED))));
        statistics.setTodo(workOrderRepository.count(todoSpecification(user)));
        statistics.setOverdue(workOrderRepository.count(todoSpecification(user)
                .and((root, query, cb) -> cb.lessThan(root.get("dueAt"), new Date()))));
        statistics.setAppliedInProgress(workOrderRepository.count(applied.and((root, query, cb) ->
                root.get("status").in(WorkOrderEnums.Status.PENDING, WorkOrderEnums.Status.PROCESSING))));
        return statistics;
    }

    public WorkOrderViews.Detail detail(User user, Integer id) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        WorkOrderViews.Detail detail = new WorkOrderViews.Detail();
        detail.setTicket(listItem(ticket));
        detail.setFormData(WorkOrderSupport.map(ticket.getFormData()));
        detail.setTemplateSnapshot(WorkOrderSupport.map(ticket.getTemplateSnapshot()));
        detail.setAssigneeSelections(WorkOrderSupport.assigneeSelections(ticket.getAssigneeSelections()));
        detail.setObservers(observers(ticket.getId()));
        List<WorkOrderTask> tasks = taskRepository
                .findByWorkOrderIdOrderByNodeIndexAscAttemptAsc(id);
        List<WorkOrderViews.TaskView> taskViews = tasks.stream().map(this::taskView).toList();
        detail.setTasks(taskViews);
        WorkOrderTask currentTask = ticket.getCurrentTaskId() == null
                ? null : tasks.stream()
                .filter(task -> task.getId().equals(ticket.getCurrentTaskId()))
                .findFirst().orElse(null);
        detail.setCurrentTask(currentTask == null ? null : taskView(currentTask));
        List<WorkOrderAction> actions =
                actionRepository.findByWorkOrderIdOrderByCreateTimeAscIdAsc(id);
        List<WorkOrderViews.AttachmentView> attachments = attachmentRepository
                .findByWorkOrderIdAndIsDeleteOrderByCreateTimeAsc(id, 0)
                .stream().map(this::attachmentView).toList();
        Map<Integer, List<WorkOrderViews.AttachmentView>> attachmentsByAction =
                attachments.stream()
                        .filter(attachment -> attachment.getActionId() != null)
                        .collect(Collectors.groupingBy(
                                WorkOrderViews.AttachmentView::getActionId,
                                LinkedHashMap::new, Collectors.toList()));
        List<WorkOrderViews.ActionView> actionViews = actions.stream()
                .map(action -> actionView(action,
                        attachmentsByAction.getOrDefault(action.getId(), List.of())))
                .toList();
        detail.setActions(actionViews);
        actionViews.stream()
                .filter(action -> action.getActionType() == WorkOrderEnums.ActionType.SUBMIT)
                .findFirst()
                .ifPresent(action -> detail.setSubmission(submissionView(action, ticket)));
        detail.setAttachments(attachments);
        detail.setFlow(buildFlow(ticket, taskViews, actionViews));
        List<String> actionNames = availableActions(ticket, currentTask, user);
        detail.setAvailableActions(actionNames);
        detail.getTicket().setCanCancel(actionNames.contains("CANCEL"));
        detail.getTicket().setCanTransfer(actionNames.contains("TRANSFER"));
        detail.setCanStart(actionNames.contains("START"));
        detail.setCanApprove(actionNames.contains("APPROVE"));
        detail.setCanComplete(actionNames.contains("COMPLETE"));
        detail.setCanReturn(actionNames.contains("RETURN"));
        detail.setCanReject(actionNames.contains("REJECT"));
        detail.setCanCancel(actionNames.contains("CANCEL"));
        detail.setCanTransfer(actionNames.contains("TRANSFER"));
        detail.setCanComment(actionNames.contains("COMMENT"));
        return detail;
    }

    public List<WorkOrderViews.ActionView> timeline(User user, Integer id) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        List<WorkOrderViews.AttachmentView> attachments = attachmentRepository
                .findByWorkOrderIdAndIsDeleteOrderByCreateTimeAsc(id, 0)
                .stream().map(this::attachmentView).toList();
        Map<Integer, List<WorkOrderViews.AttachmentView>> attachmentsByAction =
                attachments.stream()
                        .filter(attachment -> attachment.getActionId() != null)
                        .collect(Collectors.groupingBy(
                                WorkOrderViews.AttachmentView::getActionId,
                                LinkedHashMap::new, Collectors.toList()));
        return actionRepository.findByWorkOrderIdOrderByCreateTimeAscIdAsc(id)
                .stream()
                .map(action -> actionView(action,
                        attachmentsByAction.getOrDefault(action.getId(), List.of())))
                .toList();
    }

    public Map<String, Object> listFormSchema(User user, Integer templateId) {
        WorkOrderTemplateVersion version =
                templateService.requirePublishedForUser(templateId, user, accessService);
        return schemaService.createForm(version, templateId);
    }

    public Map<String, Object> createDialogSchema(User user,
                                                  String templateId,
                                                  String stage,
                                                  String ticketId) {
        if ("submit".equalsIgnoreCase(stage)) {
            Integer id = parseOptionalId(ticketId, "工单 ID");
            if (id == null) {
                throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "工单 ID 不能为空");
            }
            return submitFormSchema(user, id);
        }
        Integer id = parseOptionalId(templateId, "模板 ID");
        if (id == null) {
            accessService.requireUserOptions(user);
            return schemaService.createPickerForm();
        }
        return listFormSchema(user, id);
    }

    private Integer parseOptionalId(String value, String label) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), label + "格式不正确");
        }
    }

    public Map<String, Object> editFormSchema(User user, Integer id) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        if (ticket.getStatus() != WorkOrderEnums.Status.DRAFT) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "只有草稿工单可以编辑");
        }
        requireDraftEditor(ticket, user);
        WorkOrderTemplateVersion version = requireTicketVersion(ticket);
        return schemaService.editForm(ticket, version, observers(ticket.getId()));
    }

    public Map<String, Object> detailFormSchema(User user, Integer id) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        return schemaService.detailForm(ticket, requireTicketVersion(ticket));
    }

    public Map<String, Object> submitFormSchema(User user, Integer id) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        if (ticket.getStatus() != WorkOrderEnums.Status.DRAFT) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "只有草稿工单可以提交");
        }
        if (!Objects.equals(ticket.getApplicantId(), user.getId())) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        return schemaService.submitForm(ticket);
    }

    public Map<String, Object> actionFormSchema(User user,
                                                Integer id,
                                                WorkOrderEnums.ActionType actionType) {
        WorkOrder ticket = requireTicket(id);
        accessService.requireView(ticket, user);
        WorkOrderTask task = ticket.getCurrentTaskId() == null
                ? null : taskRepository.findById(ticket.getCurrentTaskId()).orElse(null);
        if (task == null) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单当前没有可办理任务");
        }
        if (!availableActions(ticket, task, user).contains(actionType.name())) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        return schemaService.actionForm(ticket, task, actionType);
    }

    public WorkOrder requireTicket(Integer id) {
        WorkOrder ticket = workOrderRepository.findById(id).orElseThrow(() ->
                new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单不存在"));
        if (Integer.valueOf(1).equals(ticket.getIsDelete())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单已删除");
        }
        return ticket;
    }

    public WorkOrder requireTicketByCode(String code) {
        return workOrderRepository.findByCode(code).orElseThrow(() ->
                new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单不存在"));
    }

    private WorkOrderViews.Detail doCreate(User user,
                                           WorkOrderRequest.Create request,
                                           WorkOrderEnums.Origin origin,
                                           WorkOrderEnums.CompatSource compatSource,
                                           boolean autoSubmit) {
        WorkOrderTemplateVersion version =
                templateService.requirePublishedForUser(request.getTemplateId(), user, accessService);
        if (compatSource != null && version.getCompatSource() != compatSource) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "模板与兼容来源不匹配");
        }
        String title = StringUtils.trimToEmpty(request.getTitle());
        if (title.isEmpty() || title.length() > WorkOrderConstants.MAX_TITLE_LENGTH) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单标题不合法");
        }
        List<String> priorities = priorities(version);
        String priority = StringUtils.defaultIfBlank(request.getPriority(), version.getDefaultPriority())
                .toUpperCase();
        if (!priorities.contains(priority)) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单优先级不在模板允许范围内");
        }
        Map<String, Object> formData = request.getFormData() == null
                ? new LinkedHashMap<>() : request.getFormData();
        if (formData.toString().getBytes(StandardCharsets.UTF_8).length
                > WorkOrderConstants.MAX_FORM_DATA_BYTES) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单业务数据过大");
        }
        Map<String, List<Integer>> selections = normalizeSelections(request.getAssigneeSelections());
        Date dueAt = request.getDueAt();
        if (dueAt != null && dueAt.before(new Date())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "截止时间必须晚于当前时间");
        }
        WorkOrder ticket = new WorkOrder()
                .setCode("TMP-" + UUID.randomUUID())
                .setTemplateId(request.getTemplateId())
                .setTemplateVersionId(version.getId())
                .setTemplateCode(templateCode(version.getTemplateId()))
                .setTemplateName(version.getName())
                .setTemplateSnapshot(snapshot(version))
                .setTitle(title)
                .setPriority(priority)
                .setStatus(WorkOrderEnums.Status.DRAFT)
                .setApplicantId(user.getId())
                .setApplicantName(user.getName())
                .setApplicantEmail(user.getEmail())
                .setSource(StringUtils.trimToNull(request.getSource()))
                .setExternalRef(StringUtils.trimToNull(request.getExternalRef()))
                .setOrigin(origin)
                .setCompatSource(compatSource)
                .setFormData(JacksonUtil.toJson(formData))
                .setAssigneeSelections(JacksonUtil.toJson(selections))
                .setDueAt(dueAt);
        ticket = workOrderRepository.saveAndFlush(ticket);
        ticket.setCode(String.format("WO-%s-%06d",
                new SimpleDateFormat("yyyyMMdd").format(new Date()), ticket.getId()));
        workOrderRepository.save(ticket);
        addParticipant(ticket.getId(), null, user, WorkOrderEnums.ParticipantRole.APPLICANT);
        updateObservers(ticket, request.getObserverUserIds());
        WorkOrderAction createAction = action(ticket, null, WorkOrderEnums.ActionType.CREATE, null,
                WorkOrderEnums.Status.DRAFT, user, null, null, null);
        if (!autoSubmit) {
            bindAttachments(ticket.getId(), createAction, user, request.getAttachmentIds());
            actionRepository.flush();
        }
        return detail(user, ticket.getId());
    }

    private void applyRequest(WorkOrder ticket,
                              WorkOrderTemplateVersion version,
                              WorkOrderRequest.Create request,
                              boolean submit) {
        String title = StringUtils.trimToEmpty(request.getTitle());
        if (title.isEmpty() || title.length() > WorkOrderConstants.MAX_TITLE_LENGTH) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单标题不合法");
        }
        List<String> priorities = priorities(version);
        String priority = StringUtils.defaultIfBlank(request.getPriority(), version.getDefaultPriority())
                .toUpperCase();
        if (!priorities.contains(priority)) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单优先级不在模板允许范围内");
        }
        Map<String, Object> formData = request.getFormData() == null
                ? new LinkedHashMap<>() : request.getFormData();
        if (formData.toString().getBytes(StandardCharsets.UTF_8).length
                > WorkOrderConstants.MAX_FORM_DATA_BYTES) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单业务数据过大");
        }
        ticket.setTitle(title);
        ticket.setPriority(priority);
        ticket.setDueAt(request.getDueAt());
        ticket.setFormData(JacksonUtil.toJson(formData));
        ticket.setAssigneeSelections(JacksonUtil.toJson(
                normalizeSelections(request.getAssigneeSelections())));
        if (StringUtils.isNotBlank(request.getSource())) {
            ticket.setSource(request.getSource());
        }
        if (StringUtils.isNotBlank(request.getExternalRef())) {
            ticket.setExternalRef(request.getExternalRef());
        }
    }

    private void updateObservers(WorkOrder ticket, List<Integer> observerIds) {
        List<Integer> target = new ArrayList<>();
        Map<String, Object> snapshot = WorkOrderSupport.map(ticket.getTemplateSnapshot());
        Object defaults = snapshot.get("defaultObserverUserIds");
        target.addAll(WorkOrderSupport.integers(defaults));
        target.addAll(observerIds == null ? List.of() : observerIds);
        Set<Integer> distinct = new LinkedHashSet<>();
        for (Integer id : target) {
            if (id != null && !id.equals(ticket.getApplicantId())) {
                distinct.add(id);
            }
        }
        if (distinct.size() > WorkOrderConstants.MAX_OBSERVERS) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "观察人不能超过50人");
        }
        List<WorkOrderParticipant> existing = participantRepository
                .findByWorkOrderIdOrderByIdAsc(ticket.getId()).stream()
                .filter(participant -> participant.getRole() == WorkOrderEnums.ParticipantRole.OBSERVER)
                .toList();
        existing.forEach(participant -> {
            participant.setActive(false);
            participantRepository.save(participant);
        });
        for (Integer userId : distinct) {
            User observer = userDirectory.requireSelectable(userId);
            addParticipant(ticket.getId(), null, observer, WorkOrderEnums.ParticipantRole.OBSERVER);
        }
    }

    private void validateRuntimeAssignees(WorkOrderTemplateVersion version,
                                          Map<String, List<Integer>> selections) {
        for (Map<String, Object> node : nodes(version.getWorkflowNodes())) {
            if (!"RUNTIME".equals(String.valueOf(node.get("assigneeType")))) {
                continue;
            }
            String nodeKey = String.valueOf(node.get("nodeKey"));
            List<Integer> ids = selections.getOrDefault(nodeKey, List.of());
            if (ids.isEmpty()) {
                throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(),
                        "请选择流程节点办理人：" + node.get("nodeName"));
            }
            ids.forEach(userDirectory::requireSelectable);
        }
    }

    private Map<String, List<Integer>> normalizeSelections(Map<String, List<Integer>> selections) {
        Map<String, List<Integer>> result = new LinkedHashMap<>();
        if (selections == null) {
            return result;
        }
        selections.forEach((key, ids) -> {
            if (StringUtils.isNotBlank(key) && ids != null) {
                List<Integer> normalized = ids.stream()
                        .filter(id -> id != null && id > 0)
                        .distinct()
                        .toList();
                normalized.forEach(userDirectory::requireSelectable);
                result.put(key, normalized);
            }
        });
        return result;
    }

    private void start(WorkOrder ticket, WorkOrderTask task, User user,
                       WorkOrderRequest.Action request) {
        if (task.getNodeType() != WorkOrderEnums.NodeType.PROCESS) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "只有处理节点可以开始处理");
        }
        if (!isAssignee(task.getId(), user.getId())) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        if (task.getStatus() != WorkOrderEnums.TaskStatus.PENDING) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "任务已开始或已结束");
        }
        task.setStatus(WorkOrderEnums.TaskStatus.PROCESSING);
        task.setHandlerId(user.getId());
        task.setHandlerName(user.getName());
        task.setHandlerEmail(user.getEmail());
        taskRepository.save(task);
        ticket.setStatus(WorkOrderEnums.Status.PROCESSING);
        action(ticket, task, WorkOrderEnums.ActionType.START, WorkOrderEnums.Status.PENDING,
                WorkOrderEnums.Status.PROCESSING, user, request.getComment(), null, null);
    }

    private void approve(WorkOrder ticket, WorkOrderTask task, User user,
                         WorkOrderRequest.Action request, boolean assignee) {
        if (!assignee) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        if (task.getNodeType() == WorkOrderEnums.NodeType.PROCESS) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "处理节点请使用完成动作");
        }
        requireComment(task, request.getComment());
        completeTask(task, user, WorkOrderEnums.Decision.APPROVE,
                request.getComment(), request.getResultData());
        action(ticket, task, WorkOrderEnums.ActionType.APPROVE, ticket.getStatus(),
                ticket.getStatus(), user, request.getComment(), request.getResultData(), null);
        notificationService.notifyEvent(ticket, task, WorkOrderEnums.EventType.APPROVED,
                user, request.getComment());
        advance(ticket, task, user);
    }

    private void complete(WorkOrder ticket, WorkOrderTask task, User user,
                          WorkOrderRequest.Action request, boolean assignee) {
        if (!assignee) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        if (task.getNodeType() != WorkOrderEnums.NodeType.PROCESS) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "只有处理节点可以完成");
        }
        if (task.getStatus() != WorkOrderEnums.TaskStatus.PROCESSING) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "请先开始处理");
        }
        requireComment(task, request.getComment());
        schemaService.validateResultRequired(task.getResultSchema(), request.getResultData());
        completeTask(task, user, WorkOrderEnums.Decision.COMPLETE,
                request.getComment(), request.getResultData());
        action(ticket, task, WorkOrderEnums.ActionType.COMPLETE, ticket.getStatus(),
                ticket.getStatus(), user, request.getComment(), request.getResultData(), null);
        advance(ticket, task, user);
    }

    private void returned(WorkOrder ticket, WorkOrderTask task, User user,
                          WorkOrderRequest.Action request, boolean assignee) {
        if (!assignee) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        requireComment(task, request.getComment());
        Map<String, Object> node = nodeDefinition(ticket, task.getNodeIndex());
        String target = String.valueOf(node.getOrDefault("returnTarget", "PREVIOUS"));
        int targetIndex = "SELF".equals(target) ? task.getNodeIndex() : task.getNodeIndex() - 1;
        if (targetIndex < 0) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "第一个流程节点不能退回");
        }
        completeTask(task, user, WorkOrderEnums.Decision.RETURN,
                request.getComment(), request.getResultData());
        action(ticket, task, WorkOrderEnums.ActionType.RETURN, ticket.getStatus(),
                WorkOrderEnums.Status.PENDING, user, request.getComment(),
                request.getResultData(), null);
        WorkOrderTask targetTask = activateNode(ticket, targetIndex, null);
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        notificationService.notifyEvent(ticket, targetTask, WorkOrderEnums.EventType.RETURNED,
                user, request.getComment());
        notificationService.notifyEvent(ticket, targetTask, WorkOrderEnums.EventType.TASK_ASSIGNED,
                user, null);
    }

    private void reject(WorkOrder ticket, WorkOrderTask task, User user,
                        WorkOrderRequest.Action request, boolean assignee) {
        if (!assignee) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        if (task.getNodeType() == WorkOrderEnums.NodeType.PROCESS) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "处理节点请使用完成或退回");
        }
        Map<String, Object> node = nodeDefinition(ticket, task.getNodeIndex());
        if (Boolean.FALSE.equals(node.get("allowReject"))) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "当前节点不允许拒绝");
        }
        requireComment(task, request.getComment());
        completeTask(task, user, WorkOrderEnums.Decision.REJECT,
                request.getComment(), request.getResultData());
        ticket.setStatus(WorkOrderEnums.Status.REJECTED);
        ticket.setCompletedAt(new Date());
        action(ticket, task, WorkOrderEnums.ActionType.REJECT, WorkOrderEnums.Status.PENDING,
                WorkOrderEnums.Status.REJECTED, user, request.getComment(),
                request.getResultData(), null);
        notificationService.notifyEvent(ticket, task, WorkOrderEnums.EventType.REJECTED,
                user, request.getComment());
    }

    private void transfer(WorkOrder ticket, WorkOrderTask task, User user,
                          WorkOrderRequest.Action request, boolean assignee) {
        if (!assignee && !accessService.canManage(user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        List<Integer> targetIds = request.getTransferUserIds() == null
                ? List.of() : request.getTransferUserIds().stream()
                .filter(id -> id != null && id > 0).distinct().toList();
        if (targetIds.isEmpty()) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "请选择转派对象");
        }
        List<User> targets = targetIds.stream().map(userDirectory::requireSelectable).toList();
        deactivateTaskAssignees(task.getId());
        for (User target : targets) {
            addParticipant(ticket.getId(), task.getId(), target,
                    WorkOrderEnums.ParticipantRole.ASSIGNEE);
        }
        task.setStatus(WorkOrderEnums.TaskStatus.PENDING);
        task.setHandlerId(null);
        task.setHandlerName(null);
        task.setHandlerEmail(null);
        taskRepository.save(task);
        WorkOrderEnums.Status from = ticket.getStatus();
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        action(ticket, task, WorkOrderEnums.ActionType.TRANSFER, from,
                WorkOrderEnums.Status.PENDING, user, request.getComment(), null,
                JacksonUtil.toJson(targetIds));
        notificationService.notifyEvent(ticket, task, WorkOrderEnums.EventType.TASK_ASSIGNED,
                user, request.getComment());
    }

    private void advance(WorkOrder ticket, WorkOrderTask task, User user) {
        int next = task.getNodeIndex() + 1;
        List<Map<String, Object>> nodes = snapshotNodes(ticket);
        if (next >= nodes.size()) {
            ticket.setStatus(WorkOrderEnums.Status.COMPLETED);
            ticket.setCompletedAt(new Date());
            ticket.setCurrentTaskId(null);
            ticket.setCurrentNodeKey(null);
            ticket.setCurrentNodeName(null);
            ticket.setCurrentNodeType(null);
            notificationService.notifyEvent(ticket, task, WorkOrderEnums.EventType.COMPLETED,
                    user, null);
            return;
        }
        WorkOrderTask nextTask = activateNode(ticket, next, null);
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        notificationService.notifyEvent(ticket, nextTask, WorkOrderEnums.EventType.TASK_ASSIGNED,
                user, null);
    }

    private WorkOrderTask activateNode(WorkOrder ticket, int index, Integer attempt) {
        List<Map<String, Object>> nodes = snapshotNodes(ticket);
        if (index < 0 || index >= nodes.size()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "流程节点不存在");
        }
        Map<String, Object> node = nodes.get(index);
        WorkOrderEnums.NodeType nodeType = WorkOrderEnums.NodeType.valueOf(
                String.valueOf(node.get("nodeType")));
        WorkOrderEnums.AssigneeType assigneeType = WorkOrderEnums.AssigneeType.valueOf(
                String.valueOf(node.get("assigneeType")));
        String nodeKey = String.valueOf(node.get("nodeKey"));
        List<Integer> assigneeIds = "FIXED".equals(assigneeType.name())
                ? WorkOrderSupport.integers(node.get("fixedUserIds"))
                : WorkOrderSupport.assigneeSelections(ticket.getAssigneeSelections())
                .getOrDefault(nodeKey, List.of());
        if (assigneeIds.isEmpty()) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(),
                    "流程节点没有可用办理人：" + node.get("nodeName"));
        }
        int taskAttempt = attempt == null
                ? taskRepository.findByWorkOrderIdOrderByNodeIndexAscAttemptAsc(ticket.getId())
                .stream()
                .filter(item -> item.getNodeIndex() == index)
                .map(WorkOrderTask::getAttempt)
                .max(Integer::compareTo)
                .orElse(0) + 1
                : attempt;
        WorkOrderTask task = new WorkOrderTask()
                .setWorkOrderId(ticket.getId())
                .setNodeKey(nodeKey)
                .setNodeName(String.valueOf(node.get("nodeName")))
                .setNodeType(nodeType)
                .setNodeIndex(index)
                .setAttempt(taskAttempt)
                .setStatus(WorkOrderEnums.TaskStatus.PENDING)
                .setAssigneeType(assigneeType)
                .setResultSchema(StringUtils.trimToNull(
                        node.get("resultSchema") == null ? null
                                : String.valueOf(node.get("resultSchema"))))
                .setRequireComment(Boolean.TRUE.equals(node.get("requireComment")))
                .setActivatedAt(new Date());
        task = taskRepository.saveAndFlush(task);
        for (Integer assigneeId : assigneeIds) {
            User assignee = userDirectory.requireSelectable(assigneeId);
            addParticipant(ticket.getId(), task.getId(), assignee,
                    WorkOrderEnums.ParticipantRole.ASSIGNEE);
        }
        ticket.setCurrentTaskId(task.getId());
        ticket.setCurrentNodeKey(nodeKey);
        ticket.setCurrentNodeName(String.valueOf(node.get("nodeName")));
        ticket.setCurrentNodeType(nodeType);
        return task;
    }

    private void completeTask(WorkOrderTask task, User user,
                              WorkOrderEnums.Decision decision,
                              String comment, Map<String, Object> resultData) {
        task.setStatus(WorkOrderEnums.TaskStatus.COMPLETED);
        task.setDecision(decision);
        task.setComment(comment);
        task.setResultData(resultData == null ? null : JacksonUtil.toJson(resultData));
        task.setHandlerId(user.getId());
        task.setHandlerName(user.getName());
        task.setHandlerEmail(user.getEmail());
        task.setCompletedAt(new Date());
        taskRepository.save(task);
        deactivateTaskAssignees(task.getId());
    }

    private void deactivateTaskAssignees(Integer taskId) {
        participantRepository.findByTaskIdAndRoleAndActiveTrue(
                        taskId, WorkOrderEnums.ParticipantRole.ASSIGNEE)
                .forEach(participant -> {
                    participant.setActive(false);
                    participantRepository.save(participant);
                });
    }

    private void addParticipant(Integer ticketId, Integer taskId, User user,
                                WorkOrderEnums.ParticipantRole role) {
        participantRepository.save(new WorkOrderParticipant()
                .setWorkOrderId(ticketId)
                .setTaskId(taskId)
                .setUserId(user.getId())
                .setUserName(user.getName())
                .setUserEmail(user.getEmail())
                .setRole(role)
                .setActive(true));
    }

    private boolean isAssignee(Integer taskId, Integer userId) {
        return participantRepository
                .findByTaskIdAndRoleAndActiveTrue(taskId, WorkOrderEnums.ParticipantRole.ASSIGNEE)
                .stream()
                .anyMatch(participant -> participant.getUserId().equals(userId));
    }

    private void requireComment(WorkOrderTask task, String comment) {
        if (Boolean.TRUE.equals(task.getRequireComment()) && StringUtils.isBlank(comment)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "请填写办理意见");
        }
    }

    private WorkOrderAction action(WorkOrder ticket, WorkOrderTask task,
                                   WorkOrderEnums.ActionType type,
                                   WorkOrderEnums.Status from, WorkOrderEnums.Status to,
                                   User operator, String comment, Map<String, Object> resultData,
                                   String transferUserIds) {
        return actionRepository.save(new WorkOrderAction()
                .setWorkOrderId(ticket.getId())
                .setTaskId(task == null ? null : task.getId())
                .setActionType(type)
                .setFromStatus(from)
                .setToStatus(to)
                .setOperatorId(operator == null ? null : operator.getId())
                .setOperatorName(operator == null ? null : operator.getName())
                .setOperatorEmail(operator == null ? null : operator.getEmail())
                .setComment(comment)
                .setResultData(resultData == null ? null : JacksonUtil.toJson(resultData))
                .setTransferUserIds(transferUserIds));
    }

    private void bindAttachments(Integer ticketId,
                                 WorkOrderAction action,
                                 User user,
                                 List<Integer> attachmentIds) {
        if (action == null || attachmentIds == null || attachmentIds.isEmpty()) {
            return;
        }
        List<Integer> ids = attachmentIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return;
        }
        if (ids.size() > WorkOrderConstants.MAX_ATTACHMENTS) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "单个工单附件数量已达上限");
        }
        actionRepository.flush();
        List<WorkOrderAttachment> attachments = attachmentRepository.findByIdIn(ids);
        if (attachments.size() != ids.size()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "附件不存在或不可用");
        }
        long temporaryCount = attachments.stream()
                .filter(this::isTemporaryAttachment)
                .count();
        int limit = maxAttachmentCount > 0
                ? maxAttachmentCount : WorkOrderConstants.MAX_ATTACHMENTS;
        if (temporaryCount > 0
                && attachmentRepository.countByWorkOrderIdAndIsDelete(ticketId, 0)
                + temporaryCount > limit) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "单个工单附件数量已达上限");
        }
        for (WorkOrderAttachment attachment : attachments) {
            boolean temporary = isTemporaryAttachment(attachment);
            if ((!temporary && !Objects.equals(attachment.getWorkOrderId(), ticketId))
                    || Integer.valueOf(1).equals(attachment.getIsDelete())
                    || attachment.getActionId() != null
                    || !Objects.equals(attachment.getUploaderId(), user.getId())) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "附件不属于当前工单或创建草稿，已被使用或不是当前用户上传");
            }
            if (temporary) {
                attachment.setWorkOrderId(ticketId);
            }
            attachment.setActionId(action.getId());
        }
        attachmentRepository.saveAll(attachments);
    }

    private void checkVersion(WorkOrder ticket, Long expectedVersion) {
        if (expectedVersion == null || !Objects.equals(ticket.getLockVersion(), expectedVersion)) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "工单已被其他用户更新，请刷新后重试");
        }
    }

    private boolean isTerminal(WorkOrderEnums.Status status) {
        return status == WorkOrderEnums.Status.COMPLETED
                || status == WorkOrderEnums.Status.REJECTED
                || status == WorkOrderEnums.Status.CANCELLED;
    }

    private Specification<WorkOrder> specification(User user, WorkOrderRequest.Search search) {
        String scope = StringUtils.defaultIfBlank(search.getScope(), "TODO").toUpperCase();
        boolean superAdmin = accessService.isSuperAdmin(user);
        Specification<WorkOrder> visible;
        if ("ALL".equals(scope)) {
            visible = visibleSpecification(user, superAdmin);
        } else if ("TODO".equals(scope)) {
            visible = todoSpecification(user);
        } else if ("APPLIED".equals(scope)) {
            visible = appliedSpecification(user);
        } else if ("OBSERVED".equals(scope)) {
            visible = participantSpecification(user, WorkOrderEnums.ParticipantRole.OBSERVER);
        } else {
            visible = visibleSpecification(user, superAdmin);
        }
        if (!superAdmin) {
            if (search.getApplicantId() != null && !search.getApplicantId().equals(user.getId())) {
                throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
            }
            if (search.getAssigneeId() != null && !search.getAssigneeId().equals(user.getId())) {
                throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
            }
        }
        return visible
                .and(search.getStatus() == null ? nullSpec() : status(search.getStatus()))
                .and(search.getTemplateId() == null ? nullSpec()
                        : (root, query, cb) -> cb.equal(root.get("templateId"), search.getTemplateId()))
                .and(StringUtils.isBlank(search.getPriority()) ? nullSpec()
                        : (root, query, cb) -> cb.equal(root.get("priority"),
                        search.getPriority().toUpperCase()))
                .and(search.getApplicantId() == null ? nullSpec()
                        : (root, query, cb) -> cb.equal(root.get("applicantId"), search.getApplicantId()))
                .and(search.getAssigneeId() == null ? nullSpec()
                        : assignedSpecification(search.getAssigneeId()))
                .and(search.getOverdue() == null ? nullSpec()
                        : search.getOverdue() ? overdueSpec() : notOverdueSpec())
                .and(StringUtils.isBlank(search.getKeyword()) ? nullSpec()
                        : (root, query, cb) -> cb.or(
                        cb.like(cb.lower(root.get("title")),
                                "%" + search.getKeyword().trim().toLowerCase() + "%"),
                        cb.like(cb.lower(root.get("code")),
                                "%" + search.getKeyword().trim().toLowerCase() + "%")))
                .and(search.getStartTime() == null ? nullSpec()
                        : (root, query, cb) -> cb.greaterThanOrEqualTo(
                        root.get("createTime"), search.getStartTime()))
                .and(search.getEndTime() == null ? nullSpec()
                        : (root, query, cb) -> cb.lessThanOrEqualTo(
                        root.get("createTime"), search.getEndTime()));
    }

    private Specification<WorkOrder> visibleSpecification(User user) {
        return visibleSpecification(user, accessService.isSuperAdmin(user));
    }

    private Specification<WorkOrder> visibleSpecification(User user, boolean superAdmin) {
        if (superAdmin) {
            return (root, query, cb) -> cb.equal(root.get("isDelete"), 0);
        }
        return (root, query, cb) -> cb.and(
                cb.equal(root.get("isDelete"), 0),
                cb.or(cb.equal(root.get("applicantId"), user.getId()),
                        root.get("id").in(participantSubquery(
                                cb, query, user.getId(), null, null, true))));
    }

    private Specification<WorkOrder> appliedSpecification(User user) {
        return (root, query, cb) -> cb.and(
                cb.equal(root.get("isDelete"), 0),
                cb.equal(root.get("applicantId"), user.getId()));
    }

    private Specification<WorkOrder> todoSpecification(User user) {
        return (root, query, cb) -> cb.and(
                cb.equal(root.get("isDelete"), 0),
                root.get("status").in(WorkOrderEnums.Status.PENDING, WorkOrderEnums.Status.PROCESSING),
                root.get("id").in(participantSubquery(cb, query, user.getId(), true,
                        WorkOrderEnums.ParticipantRole.ASSIGNEE)));
    }

    private Specification<WorkOrder> participantSpecification(User user,
                                                              WorkOrderEnums.ParticipantRole role) {
        return (root, query, cb) -> cb.and(
                cb.equal(root.get("isDelete"), 0),
                root.get("id").in(participantSubquery(cb, query, user.getId(), true, role)));
    }

    private Specification<WorkOrder> assignedSpecification(Integer userId) {
        return (root, query, cb) -> root.get("id").in(
                participantSubquery(cb, query, userId, true,
                        WorkOrderEnums.ParticipantRole.ASSIGNEE));
    }

    private Specification<WorkOrder> status(WorkOrderEnums.Status status) {
        return (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    private Specification<WorkOrder> overdueSpec() {
        return (root, query, cb) -> cb.and(
                root.get("status").in(WorkOrderEnums.Status.PENDING, WorkOrderEnums.Status.PROCESSING),
                cb.lessThan(root.get("dueAt"), new Date()));
    }

    private Specification<WorkOrder> notOverdueSpec() {
        return (root, query, cb) -> cb.or(
                cb.isNull(root.get("dueAt")),
                cb.greaterThanOrEqualTo(root.get("dueAt"), new Date()),
                root.get("status").in(WorkOrderEnums.Status.COMPLETED,
                        WorkOrderEnums.Status.REJECTED, WorkOrderEnums.Status.CANCELLED));
    }

    private Specification<WorkOrder> nullSpec() {
        return (root, query, cb) -> cb.conjunction();
    }

    private Subquery<Integer> participantSubquery(CriteriaBuilder cb,
                                                  CriteriaQuery<?> query,
                                                  Integer userId,
                                                  Boolean active,
                                                  WorkOrderEnums.ParticipantRole role) {
        return participantSubquery(cb, query, userId, active, role, false);
    }

    private Subquery<Integer> participantSubquery(CriteriaBuilder cb,
                                                  CriteriaQuery<?> query,
                                                  Integer userId,
                                                  Boolean active,
                                                  WorkOrderEnums.ParticipantRole role,
                                                  boolean hideInactiveObservers) {
        Subquery<Integer> subquery = query.subquery(Integer.class);
        Root<WorkOrderParticipant> participant = subquery.from(WorkOrderParticipant.class);
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(participant.get("userId"), userId));
        if (Boolean.TRUE.equals(active)) {
            predicates.add(cb.isTrue(participant.get("active")));
        } else if (hideInactiveObservers) {
            predicates.add(cb.or(
                    cb.isTrue(participant.get("active")),
                    cb.notEqual(participant.get("role"),
                            WorkOrderEnums.ParticipantRole.OBSERVER)));
        }
        if (role != null) {
            predicates.add(cb.equal(participant.get("role"), role));
        }
        subquery.select(participant.get("workOrderId"));
        subquery.where(cb.and(predicates.toArray(new Predicate[0])));
        return subquery;
    }

    private WorkOrderViews.ListItem listItem(WorkOrder ticket) {
        WorkOrderViews.ListItem item = new WorkOrderViews.ListItem();
        item.setId(ticket.getId());
        item.setCode(ticket.getCode());
        item.setTitle(ticket.getTitle());
        item.setTemplateId(ticket.getTemplateId());
        item.setTemplateCode(ticket.getTemplateCode());
        item.setTemplateName(ticket.getTemplateName());
        item.setPriority(ticket.getPriority());
        item.setStatus(ticket.getStatus());
        item.setStatusLabel(WorkOrderSupport.statusLabel(ticket.getStatus(),
                ticket.getCurrentNodeType()));
        item.setCurrentNodeKey(ticket.getCurrentNodeKey());
        item.setCurrentNodeName(ticket.getCurrentNodeName());
        item.setCurrentNodeType(ticket.getCurrentNodeType());
        item.setApplicantId(ticket.getApplicantId());
        item.setApplicantName(ticket.getApplicantName());
        item.setSource(ticket.getSource());
        item.setExternalRef(ticket.getExternalRef());
        item.setOrigin(ticket.getOrigin());
        item.setCompatSource(ticket.getCompatSource());
        item.setDueAt(ticket.getDueAt());
        item.setOverdue(!isTerminal(ticket.getStatus())
                && ticket.getDueAt() != null && ticket.getDueAt().before(new Date()));
        item.setSubmittedAt(ticket.getSubmittedAt());
        item.setCompletedAt(ticket.getCompletedAt());
        item.setCancelledAt(ticket.getCancelledAt());
        item.setCreateTime(ticket.getCreateTime());
        item.setUpdateTime(ticket.getUpdateTime());
        item.setLockVersion(ticket.getLockVersion());
        return item;
    }

    private WorkOrderViews.ListItem listItem(WorkOrder ticket, User user, boolean superAdmin,
                                             boolean manage,
                                             Map<Integer, WorkOrderTask> currentTasks,
                                             Set<Integer> assignedTaskIds) {
        WorkOrderViews.ListItem item = listItem(ticket);
        boolean terminal = isTerminal(ticket.getStatus());
        item.setCanCancel(!terminal && accessService.canCancel(ticket, user, superAdmin));
        WorkOrderTask current = ticket.getCurrentTaskId() == null
                ? null : currentTasks.get(ticket.getCurrentTaskId());
        item.setCanTransfer(!terminal && current != null
                && (manage || assignedTaskIds.contains(current.getId())));
        return item;
    }

    private Map<Integer, WorkOrderTask> currentTasks(List<WorkOrder> tickets) {
        List<Integer> taskIds = tickets.stream()
                .map(WorkOrder::getCurrentTaskId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (taskIds.isEmpty()) {
            return Map.of();
        }
        return taskRepository.findByIdIn(taskIds).stream()
                .collect(Collectors.toMap(WorkOrderTask::getId, task -> task));
    }

    private Set<Integer> assignedTaskIds(Map<Integer, WorkOrderTask> currentTasks,
                                         User user,
                                         boolean manage) {
        if (manage || currentTasks.isEmpty()) {
            return Set.of();
        }
        return participantRepository.findByTaskIdInAndRoleAndActiveTrue(
                        new ArrayList<>(currentTasks.keySet()),
                        WorkOrderEnums.ParticipantRole.ASSIGNEE).stream()
                .filter(participant -> Objects.equals(participant.getUserId(), user.getId()))
                .map(WorkOrderParticipant::getTaskId)
                .collect(Collectors.toSet());
    }

    private WorkOrderViews.TaskView taskView(WorkOrderTask task) {
        WorkOrderViews.TaskView view = new WorkOrderViews.TaskView();
        view.setId(task.getId());
        view.setNodeKey(task.getNodeKey());
        view.setNodeName(task.getNodeName());
        view.setNodeType(task.getNodeType());
        view.setNodeIndex(task.getNodeIndex());
        view.setAttempt(task.getAttempt());
        view.setStatus(task.getStatus());
        view.setAssigneeType(task.getAssigneeType());
        view.setResultSchema(task.getResultSchema());
        view.setRequireComment(task.getRequireComment());
        view.setResultData(WorkOrderSupport.map(task.getResultData()));
        view.setDecision(task.getDecision());
        view.setComment(task.getComment());
        view.setHandlerId(task.getHandlerId());
        view.setHandlerName(task.getHandlerName());
        view.setHandlerEmail(task.getHandlerEmail());
        List<WorkOrderViews.UserOption> assignees = participantRepository
                .findByTaskIdAndRoleOrderByIdAsc(task.getId(), WorkOrderEnums.ParticipantRole.ASSIGNEE)
                .stream()
                .map(participant -> {
                    WorkOrderViews.UserOption option = new WorkOrderViews.UserOption();
                    option.setId(participant.getUserId());
                    option.setName(participant.getUserName());
                    option.setEmail(participant.getUserEmail());
                    return option;
                }).toList();
        view.setAssignees(assignees);
        view.setAssigneeNames(assignees.stream()
                .map(WorkOrderViews.UserOption::getName)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .reduce((left, right) -> left + "、" + right)
                .orElse(""));
        view.setActivatedAt(task.getActivatedAt());
        view.setCompletedAt(task.getCompletedAt());
        view.setCreateTime(task.getCreateTime());
        return view;
    }

    private WorkOrderViews.ActionView actionView(WorkOrderAction action,
                                                 List<WorkOrderViews.AttachmentView> attachments) {
        WorkOrderViews.ActionView view = new WorkOrderViews.ActionView();
        view.setId(action.getId());
        view.setTaskId(action.getTaskId());
        view.setActionType(action.getActionType());
        view.setFromStatus(action.getFromStatus());
        view.setToStatus(action.getToStatus());
        view.setOperatorId(action.getOperatorId());
        view.setOperatorName(action.getOperatorName());
        view.setOperatorEmail(action.getOperatorEmail());
        view.setComment(action.getComment());
        view.setResultData(WorkOrderSupport.map(action.getResultData()));
        view.setCreateTime(action.getCreateTime());
        view.setTransferUsers(WorkOrderSupport.integers(action.getTransferUserIds()).stream()
                .map(id -> {
                    WorkOrderViews.UserOption option = new WorkOrderViews.UserOption();
                    option.setId(id);
                    return option;
                }).toList());
        view.setAttachments(attachments == null ? List.of() : attachments);
        return view;
    }

    private WorkOrderViews.AttachmentView attachmentView(WorkOrderAttachment attachment) {
        WorkOrderViews.AttachmentView view = new WorkOrderViews.AttachmentView();
        view.setId(attachment.getId());
        view.setAttachmentId(attachment.getId());
        view.setActionId(attachment.getActionId());
        view.setFileName(attachment.getFileName());
        view.setContentType(attachment.getContentType());
        view.setFileSize(attachment.getFileSize());
        view.setUploaderId(attachment.getUploaderId());
        view.setUploaderName(attachment.getUploaderName());
        view.setCreateTime(attachment.getCreateTime());
        if (attachment.getWorkOrderId() != null
                && attachment.getWorkOrderId() > WorkOrderConstants.TEMP_ATTACHMENT_WORK_ORDER_ID) {
            view.setDownloadUrl("/zenvis/api/v1/work-order/" + attachment.getWorkOrderId()
                    + "/attachment/" + attachment.getId() + "/download");
        }
        return view;
    }

    private boolean isTemporaryAttachment(WorkOrderAttachment attachment) {
        return attachment.getWorkOrderId() == null
                || attachment.getWorkOrderId() == WorkOrderConstants.TEMP_ATTACHMENT_WORK_ORDER_ID;
    }

    private List<WorkOrderViews.FlowNode> buildFlow(
            WorkOrder ticket,
            List<WorkOrderViews.TaskView> tasks,
            List<WorkOrderViews.ActionView> actions) {
        List<WorkOrderViews.FlowNode> flow = new ArrayList<>();
        WorkOrderViews.ActionView submitAction = actions.stream()
                .filter(action -> action.getActionType() == WorkOrderEnums.ActionType.SUBMIT)
                .findFirst()
                .orElse(null);
        WorkOrderViews.FlowNode submit = new WorkOrderViews.FlowNode();
        submit.setKey("submit");
        submit.setTitle("提交工单");
        submit.setKind("SUBMIT");
        submit.setKindLabel("提交");
        submit.setStatus(ticket.getSubmittedAt() == null ? "DRAFT" : "COMPLETED");
        submit.setStatusLabel(ticket.getSubmittedAt() == null ? "草稿" : "已提交");
        submit.setTone(ticket.getSubmittedAt() == null ? "default" : "success");
        submit.setCurrent(ticket.getStatus() == WorkOrderEnums.Status.DRAFT);
        submit.setAssigneeNames(ticket.getApplicantName());
        submit.setComment(submitAction == null ? null : submitAction.getComment());
        submit.setTime(ticket.getSubmittedAt() != null
                ? ticket.getSubmittedAt()
                : submitAction == null ? ticket.getCreateTime() : submitAction.getCreateTime());
        submit.setAttachments(submitAction == null
                ? List.of() : submitAction.getAttachments());
        flow.add(submit);

        Map<Integer, List<WorkOrderViews.TaskView>> tasksByNode = tasks.stream()
                .collect(Collectors.groupingBy(WorkOrderViews.TaskView::getNodeIndex,
                        LinkedHashMap::new, Collectors.toList()));
        Map<Integer, List<WorkOrderViews.ActionView>> actionsByTask = actions.stream()
                .filter(action -> action.getTaskId() != null)
                .collect(Collectors.groupingBy(WorkOrderViews.ActionView::getTaskId,
                        LinkedHashMap::new, Collectors.toList()));
        List<Map<String, Object>> nodes = snapshotNodes(ticket);
        for (int index = 0; index < nodes.size(); index++) {
            Map<String, Object> node = nodes.get(index);
            List<WorkOrderViews.TaskView> nodeTasks =
                    tasksByNode.getOrDefault(index, List.of());
            WorkOrderViews.FlowNode flowNode = new WorkOrderViews.FlowNode();
            flowNode.setKey("node-" + index);
            flowNode.setNodeIndex(index);
            flowNode.setTitle(String.valueOf(node.getOrDefault("nodeName", "流程节点")));
            WorkOrderEnums.NodeType nodeType = nodeTasks.isEmpty()
                    ? WorkOrderEnums.NodeType.valueOf(String.valueOf(node.get("nodeType")))
                    : nodeTasks.get(nodeTasks.size() - 1).getNodeType();
            flowNode.setKind(nodeType.name());
            flowNode.setKindLabel(nodeTypeLabel(nodeType));
            if (nodeTasks.isEmpty()) {
                flowNode.setStatus("WAITING");
                flowNode.setStatusLabel("待开始");
                flowNode.setTone("default");
            } else {
                WorkOrderViews.TaskView latest = nodeTasks.get(nodeTasks.size() - 1);
                List<WorkOrderViews.FlowAttempt> attempts = nodeTasks.stream()
                        .map(this::flowAttempt)
                        .toList();
                flowNode.setAttempts(attempts);
                flowNode.setStatus(latest.getStatus().name());
                flowNode.setStatusLabel(taskStatusLabel(latest));
                flowNode.setTone(taskTone(latest));
                flowNode.setCurrent(nodeTasks.stream()
                        .anyMatch(task -> Objects.equals(task.getId(), ticket.getCurrentTaskId())));
                flowNode.setAssigneeNames(latest.getAssigneeNames());
                flowNode.setHandlerName(latest.getHandlerName());
                flowNode.setDecision(latest.getDecision() == null
                        ? null : latest.getDecision().name());
                flowNode.setDecisionLabel(decisionLabel(latest.getDecision()));
                flowNode.setComment(latest.getComment());
                flowNode.setTime(latest.getCompletedAt() != null
                        ? latest.getCompletedAt() : latest.getActivatedAt());
                flowNode.setEvents(nodeTasks.stream()
                        .flatMap(task -> actionsByTask.getOrDefault(task.getId(), List.of())
                                .stream())
                        .filter(action -> action.getActionType() == WorkOrderEnums.ActionType.COMMENT
                                || action.getActionType() == WorkOrderEnums.ActionType.TRANSFER)
                        .map(this::flowEvent)
                        .toList());
            }
            flow.add(flowNode);
        }

        WorkOrderViews.FlowNode end = new WorkOrderViews.FlowNode();
        end.setKey("end");
        end.setTitle("流程结束");
        end.setKind("END");
        end.setKindLabel("结束");
        end.setStatus(ticket.getStatus().name());
        end.setStatusLabel(switch (ticket.getStatus()) {
            case DRAFT -> "未提交";
            case PENDING, PROCESSING -> "流程进行中";
            case COMPLETED -> "已完成";
            case REJECTED -> "已拒绝";
            case CANCELLED -> "已取消";
        });
        end.setTone(ticketTone(ticket.getStatus()));
        end.setTime(ticket.getCompletedAt() != null
                ? ticket.getCompletedAt() : ticket.getCancelledAt());
        actions.stream()
                .filter(action -> action.getActionType() == WorkOrderEnums.ActionType.CANCEL)
                .reduce((left, right) -> right)
                .ifPresent(action -> end.setComment(action.getComment()));
        flow.add(end);

        return flow;
    }

    private WorkOrderViews.SubmissionView submissionView(WorkOrderViews.ActionView action,
                                                         WorkOrder ticket) {
        WorkOrderViews.SubmissionView submission = new WorkOrderViews.SubmissionView();
        submission.setComment(action.getComment());
        submission.setSubmittedAt(ticket.getSubmittedAt());
        submission.setAttachments(action.getAttachments());
        return submission;
    }

    private WorkOrderViews.FlowAttempt flowAttempt(WorkOrderViews.TaskView task) {
        WorkOrderViews.FlowAttempt attempt = new WorkOrderViews.FlowAttempt();
        attempt.setId(task.getId());
        attempt.setAttempt(task.getAttempt());
        attempt.setStatus(task.getStatus().name());
        attempt.setStatusLabel(taskStatusLabel(task));
        attempt.setTone(taskTone(task));
        attempt.setAssigneeNames(task.getAssigneeNames());
        attempt.setHandlerName(task.getHandlerName());
        attempt.setDecision(task.getDecision() == null ? null : task.getDecision().name());
        attempt.setDecisionLabel(decisionLabel(task.getDecision()));
        attempt.setComment(task.getComment());
        attempt.setTime(task.getCompletedAt() != null
                ? task.getCompletedAt() : task.getActivatedAt());
        return attempt;
    }

    private WorkOrderViews.FlowEvent flowEvent(WorkOrderViews.ActionView action) {
        WorkOrderViews.FlowEvent event = new WorkOrderViews.FlowEvent();
        event.setId(action.getId());
        event.setActionType(action.getActionType());
        event.setActionLabel(actionLabel(action.getActionType()));
        event.setOperatorId(action.getOperatorId());
        event.setOperatorName(action.getOperatorName());
        event.setComment(action.getComment());
        event.setCreateTime(action.getCreateTime());
        event.setAttachments(action.getAttachments());
        return event;
    }

    private String nodeTypeLabel(WorkOrderEnums.NodeType nodeType) {
        return switch (nodeType) {
            case APPROVAL -> "审批";
            case PROCESS -> "处理";
            case REVIEW -> "复核";
        };
    }

    private String taskStatusLabel(WorkOrderViews.TaskView task) {
        if (task.getStatus() == WorkOrderEnums.TaskStatus.COMPLETED
                && task.getDecision() != null) {
            return decisionLabel(task.getDecision());
        }
        return switch (task.getStatus()) {
            case PENDING -> WorkOrderSupport.statusLabel(WorkOrderEnums.Status.PENDING,
                    task.getNodeType());
            case PROCESSING -> "处理中";
            case COMPLETED -> "已完成";
            case CANCELLED -> "已取消";
        };
    }

    private String taskTone(WorkOrderViews.TaskView task) {
        if (task.getStatus() == WorkOrderEnums.TaskStatus.CANCELLED) {
            return "danger";
        }
        if (task.getDecision() == WorkOrderEnums.Decision.REJECT) {
            return "danger";
        }
        if (task.getDecision() == WorkOrderEnums.Decision.RETURN) {
            return "warning";
        }
        return switch (task.getStatus()) {
            case PENDING -> "warning";
            case PROCESSING -> "primary";
            case COMPLETED -> task.getDecision() == WorkOrderEnums.Decision.CANCEL
                    ? "danger" : "success";
            case CANCELLED -> "danger";
        };
    }

    private String ticketTone(WorkOrderEnums.Status status) {
        return switch (status) {
            case COMPLETED -> "success";
            case REJECTED, CANCELLED -> "danger";
            case PENDING, PROCESSING -> "primary";
            default -> "default";
        };
    }

    private String decisionLabel(WorkOrderEnums.Decision decision) {
        if (decision == null) {
            return null;
        }
        return switch (decision) {
            case APPROVE -> "已通过";
            case COMPLETE -> "已完成";
            case RETURN -> "已退回";
            case REJECT -> "已拒绝";
            case CANCEL -> "已取消";
        };
    }

    private String actionLabel(WorkOrderEnums.ActionType actionType) {
        if (actionType == null) {
            return null;
        }
        return switch (actionType) {
            case CREATE -> "创建";
            case SUBMIT -> "提交";
            case START -> "开始处理";
            case APPROVE -> "通过";
            case COMPLETE -> "完成";
            case RETURN -> "退回";
            case REJECT -> "拒绝";
            case TRANSFER -> "转派";
            case COMMENT -> "评论";
            case CANCEL -> "取消";
            case ATTACHMENT_ADD -> "上传附件";
            case ATTACHMENT_DELETE -> "删除附件";
        };
    }

    private List<WorkOrderViews.UserOption> observers(Integer ticketId) {
        return participantRepository.findByWorkOrderIdOrderByIdAsc(ticketId).stream()
                .filter(participant -> participant.getRole() == WorkOrderEnums.ParticipantRole.OBSERVER)
                .filter(participant -> Boolean.TRUE.equals(participant.getActive()))
                .map(participant -> {
                    WorkOrderViews.UserOption option = new WorkOrderViews.UserOption();
                    option.setId(participant.getUserId());
                    option.setName(participant.getUserName());
                    option.setEmail(participant.getUserEmail());
                    return option;
                }).toList();
    }

    private List<String> availableActions(WorkOrder ticket, WorkOrderTask task, User user) {
        if (isTerminal(ticket.getStatus())) {
            return List.of();
        }
        List<String> actions = new ArrayList<>();
        boolean assignee = task != null && isAssignee(task.getId(), user.getId());
        if (assignee) {
            if (task.getNodeType() == WorkOrderEnums.NodeType.PROCESS) {
                if (task.getStatus() == WorkOrderEnums.TaskStatus.PENDING) {
                    actions.add("START");
                }
                if (task.getStatus() == WorkOrderEnums.TaskStatus.PROCESSING) {
                    actions.add("COMPLETE");
                }
            } else {
                actions.add("APPROVE");
                Map<String, Object> node = nodeDefinition(ticket, task.getNodeIndex());
                if (!Boolean.FALSE.equals(node.get("allowReject"))) {
                    actions.add("REJECT");
                }
            }
            if (task.getNodeIndex() > 0
                    || "SELF".equals(String.valueOf(nodeDefinition(ticket, task.getNodeIndex())
                    .getOrDefault("returnTarget", "PREVIOUS")))) {
                actions.add("RETURN");
            }
            actions.add("TRANSFER");
        } else if (task != null && accessService.canManage(user)) {
            actions.add("TRANSFER");
        }
        if (accessService.canCancel(ticket, user)) {
            actions.add("CANCEL");
        }
        if (ticket.getStatus() != WorkOrderEnums.Status.DRAFT) {
            actions.add("COMMENT");
        }
        return actions;
    }

    private WorkOrderTemplateVersion requireTicketVersion(WorkOrder ticket) {
        return versionRepository.findById(ticket.getTemplateVersionId()).orElseThrow(() ->
                new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单模板版本不存在"));
    }

    private void requireDraftEditor(WorkOrder ticket, User user) {
        if (!Objects.equals(ticket.getApplicantId(), user.getId())
                && !accessService.canManage(user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }

    private List<Map<String, Object>> snapshotNodes(WorkOrder ticket) {
        Map<String, Object> snapshot = WorkOrderSupport.map(ticket.getTemplateSnapshot());
        Object nodes = snapshot.get("workflowNodes");
        if (!(nodes instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> value = new LinkedHashMap<>();
                map.forEach((key, val) -> value.put(String.valueOf(key), val));
                result.add(value);
            }
        }
        return result;
    }

    private Map<String, Object> nodeDefinition(WorkOrder ticket, int index) {
        List<Map<String, Object>> nodes = snapshotNodes(ticket);
        if (index < 0 || index >= nodes.size()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "流程节点不存在");
        }
        return nodes.get(index);
    }

    private String snapshotString(WorkOrder ticket, String key) {
        Object value = WorkOrderSupport.map(ticket.getTemplateSnapshot()).get(key);
        if (value == null) {
            return null;
        }
        return value instanceof String text ? text : JacksonUtil.toJson(value);
    }

    private String snapshot(WorkOrderTemplateVersion version) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("templateId", version.getTemplateId());
        snapshot.put("templateVersionId", version.getId());
        snapshot.put("version", version.getVersion());
        snapshot.put("name", version.getName());
        snapshot.put("category", version.getCategory());
        snapshot.put("description", version.getDescription());
        snapshot.put("priorityOptions", priorities(version));
        snapshot.put("defaultPriority", version.getDefaultPriority());
        snapshot.put("slaHours", version.getSlaHours());
        snapshot.put("formSchema", WorkOrderSupport.maps(version.getFormSchema()));
        snapshot.put("workflowNodes", WorkOrderSupport.maps(version.getWorkflowNodes()));
        snapshot.put("notificationEvents", WorkOrderSupport.maps(version.getNotificationEvents()));
        snapshot.put("visibleUserIds", WorkOrderSupport.integers(version.getVisibleUserIds()));
        snapshot.put("defaultObserverUserIds",
                WorkOrderSupport.integers(version.getDefaultObserverUserIds()));
        snapshot.put("compatSource", version.getCompatSource() == null
                ? null : version.getCompatSource().name());
        return JacksonUtil.toJson(snapshot);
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
        return WorkOrderSupport.maps(json);
    }

    private WorkOrderTemplateVersion resolveCompatVersion(WorkOrderEnums.CompatSource source,
                                                          String templateCode) {
        if (StringUtils.isNotBlank(templateCode)) {
            WorkOrderTemplate template = templateRepository.findByCode(templateCode.trim())
                    .orElseThrow(() -> new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                            "TEMPLATE_NOT_CONFIGURED"));
            if (template.getPublishedVersionId() == null
                    || template.getStatus() != WorkOrderEnums.TemplateStatus.ENABLED) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "TEMPLATE_NOT_CONFIGURED");
            }
            WorkOrderTemplateVersion version = versionRepository
                    .findById(template.getPublishedVersionId()).orElseThrow(() ->
                            new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                                    "TEMPLATE_NOT_CONFIGURED"));
            if (version.getCompatSource() != null && version.getCompatSource() != source) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "模板兼容来源不匹配");
            }
            return version;
        }
        List<WorkOrderTemplateVersion> versions = versionRepository
                .findByStatusAndCompatSource(WorkOrderEnums.VersionStatus.PUBLISHED, source)
                .stream()
                .filter(version -> templateRepository.findById(version.getTemplateId())
                        .map(template -> template.getStatus() == WorkOrderEnums.TemplateStatus.ENABLED
                                && !Integer.valueOf(1).equals(template.getIsDelete()))
                        .orElse(false))
                .toList();
        if (versions.isEmpty()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "TEMPLATE_NOT_CONFIGURED");
        }
        if (versions.size() > 1) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "存在多个兼容模板，请指定 template_code");
        }
        WorkOrderTemplate template = templateRepository.findById(versions.get(0).getTemplateId())
                .orElseThrow(() -> new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "TEMPLATE_NOT_CONFIGURED"));
        if (template.getStatus() != WorkOrderEnums.TemplateStatus.ENABLED) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "TEMPLATE_NOT_CONFIGURED");
        }
        return versions.get(0);
    }

    private Map<String, List<Integer>> firstRuntimeSelections(WorkOrderTemplateVersion version,
                                                              Integer assigneeId) {
        Map<String, List<Integer>> result = new LinkedHashMap<>();
        List<Map<String, Object>> nodes = WorkOrderSupport.maps(version.getWorkflowNodes());
        for (Map<String, Object> node : nodes) {
            if (!WorkOrderEnums.AssigneeType.RUNTIME.name()
                    .equals(String.valueOf(node.get("assigneeType")))) {
                continue;
            }
            if (assigneeId == null) {
                throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(),
                        "兼容接口必须提供办理人");
            }
            result.put(String.valueOf(node.get("nodeKey")), List.of(assigneeId));
        }
        return result;
    }

    private Date parseTime(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        String[] patterns = {"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd"};
        for (String pattern : patterns) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(pattern);
                format.setLenient(false);
                return format.parse(value.trim());
            } catch (ParseException ignored) {
                // try next pattern
            }
        }
        throw new ApiException(ResultCodeEnum.INVALID_TIME);
    }

    private String legacyStatus(WorkOrderViews.ListItem ticket,
                                WorkOrderEnums.CompatSource source) {
        if (source == WorkOrderEnums.CompatSource.ONESOC) {
            return switch (ticket.getStatus()) {
                case PROCESSING -> "IN_PROGRESS";
                case COMPLETED, REJECTED, CANCELLED -> "CLOSED";
                case PENDING -> ticket.getCurrentNodeType() == WorkOrderEnums.NodeType.REVIEW
                        ? "PENDING_REVIEW" : "PENDING";
                default -> "PENDING";
            };
        }
        return switch (ticket.getStatus()) {
            case PROCESSING -> "PROCESSING";
            case COMPLETED, REJECTED, CANCELLED -> "COMPLETED";
            default -> "PENDING";
        };
    }

    private String templateCode(Integer templateId) {
        return templateRepository.findById(templateId).map(WorkOrderTemplate::getCode).orElse("");
    }

    private String hash(Object value) {
        try {
            byte[] content = JacksonUtil.toJson(value).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (Exception e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "幂等请求摘要计算失败");
        }
    }
}
