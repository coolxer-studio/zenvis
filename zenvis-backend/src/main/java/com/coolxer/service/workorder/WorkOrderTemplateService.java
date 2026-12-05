package com.coolxer.service.workorder;

import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrderTemplate;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.dao.mysql.repository.WorkOrderRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateVersionRepository;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.system.vo.NotificationOptionsVo;
import com.coolxer.model.system.vo.NotificationSourceOptionVo;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.service.notification.NotificationLinkRenderer;
import com.coolxer.service.notification.NotificationSourceService;
import com.coolxer.utils.JacksonUtil;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 工单模板与版本管理。
 */
@Service
public class WorkOrderTemplateService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[a-z][a-z0-9_-]{1,63}$");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z_][A-Za-z0-9_]*)}");

    private final WorkOrderTemplateRepository templateRepository;
    private final WorkOrderTemplateVersionRepository versionRepository;
    private final WorkOrderRepository workOrderRepository;
    private final WorkOrderSchemaService schemaService;
    private final WorkOrderUserDirectory userDirectory;
    private final NotificationSourceService notificationSourceService;
    private final NotificationLinkRenderer linkRenderer;

    public WorkOrderTemplateService(WorkOrderTemplateRepository templateRepository,
                                    WorkOrderTemplateVersionRepository versionRepository,
                                    WorkOrderRepository workOrderRepository,
                                    WorkOrderSchemaService schemaService,
                                    WorkOrderUserDirectory userDirectory,
                                    NotificationSourceService notificationSourceService,
                                    NotificationLinkRenderer linkRenderer) {
        this.templateRepository = templateRepository;
        this.versionRepository = versionRepository;
        this.workOrderRepository = workOrderRepository;
        this.schemaService = schemaService;
        this.userDirectory = userDirectory;
        this.notificationSourceService = notificationSourceService;
        this.linkRenderer = linkRenderer;
    }

    @Transactional
    public WorkOrderViews.TemplateSummary create(User user, WorkOrderRequest.Template request) {
        String code = StringUtils.trimToEmpty(request.getCode()).toLowerCase();
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "模板编码必须以小写字母开头，仅支持小写字母、数字、下划线和短横线");
        }
        if (templateRepository.findByCode(code).isPresent()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "模板编码已存在");
        }
        WorkOrderTemplate template = templateRepository.save(new WorkOrderTemplate()
                .setCode(code)
                .setName(request.getName().trim())
                .setCategory(request.getCategory())
                .setDescription(request.getDescription())
                .setStatus(WorkOrderEnums.TemplateStatus.ENABLED));

        WorkOrderTemplateVersion version = new WorkOrderTemplateVersion()
                .setTemplateId(template.getId())
                .setVersion(1)
                .setStatus(WorkOrderEnums.VersionStatus.DRAFT)
                .setName(template.getName())
                .setCategory(template.getCategory())
                .setDescription(template.getDescription())
                .setPriorityOptions(JacksonUtil.toJson(WorkOrderConstants.DEFAULT_PRIORITIES))
                .setDefaultPriority("MEDIUM")
                .setSlaHours(0)
                .setFormSchema(defaultFormSchema())
                .setWorkflowNodes(JacksonUtil.toJson(defaultWorkflowNodes()))
                .setNotificationEvents(JacksonUtil.toJson(defaultNotificationEvents()))
                .setVisibleUserIds("[]")
                .setDefaultObserverUserIds("[]");
        version = versionRepository.save(version);
        template.setDraftVersionId(version.getId());
        templateRepository.save(template);
        return summary(template);
    }

    public PageRowsVo<WorkOrderViews.TemplateSummary> list(WorkOrderRequest.TemplateSearch search) {
        String keyword = StringUtils.trimToNull(search.getKeyword());
        List<WorkOrderTemplate> all = templateRepository.findByIsDeleteOrderByUpdateTimeDesc(0)
                .stream()
                .filter(template -> search.getStatus() == null || search.getStatus() == template.getStatus())
                .filter(template -> keyword == null
                        || StringUtils.containsIgnoreCase(template.getName(), keyword)
                        || StringUtils.containsIgnoreCase(template.getCode(), keyword))
                .sorted(Comparator.comparing(WorkOrderTemplate::getUpdateTime,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        int perPage = Math.max(1, search.getPerPage());
        int from = Math.min((Math.max(1, search.getPage()) - 1) * perPage, all.size());
        int to = Math.min(from + perPage, all.size());
        List<WorkOrderViews.TemplateSummary> rows = all.subList(from, to).stream()
                .map(this::summary)
                .toList();
        return new PageRowsVo<>(rows, all.size());
    }

    public WorkOrderViews.TemplateSummary detail(Integer id) {
        return summary(requireTemplate(id));
    }

    @Transactional
    public WorkOrderViews.TemplateSummary createDraft(Integer id, User user) {
        WorkOrderTemplate template = requireTemplate(id);
        if (template.getDraftVersionId() != null) {
            return summary(template);
        }
        WorkOrderTemplateVersion latest = template.getPublishedVersionId() == null
                ? versionRepository.findByTemplateIdOrderByVersionDesc(id).stream().findFirst().orElse(null)
                : requireVersion(template.getPublishedVersionId());
        int nextVersion = versionRepository.findByTemplateIdOrderByVersionDesc(id).stream()
                .map(WorkOrderTemplateVersion::getVersion)
                .max(Integer::compareTo)
                .orElse(0) + 1;
        WorkOrderTemplateVersion draft = new WorkOrderTemplateVersion()
                .setTemplateId(id)
                .setVersion(nextVersion)
                .setStatus(WorkOrderEnums.VersionStatus.DRAFT)
                .setName(latest == null ? template.getName() : latest.getName())
                .setCategory(latest == null ? template.getCategory() : latest.getCategory())
                .setDescription(latest == null ? template.getDescription() : latest.getDescription())
                .setPriorityOptions(latest == null
                        ? JacksonUtil.toJson(WorkOrderConstants.DEFAULT_PRIORITIES)
                        : latest.getPriorityOptions())
                .setDefaultPriority(latest == null ? "MEDIUM" : latest.getDefaultPriority())
                .setSlaHours(latest == null ? 0 : latest.getSlaHours())
                .setFormSchema(latest == null ? defaultFormSchema() : latest.getFormSchema())
                .setWorkflowNodes(latest == null
                        ? JacksonUtil.toJson(defaultWorkflowNodes()) : latest.getWorkflowNodes())
                .setNotificationEvents(latest == null
                        ? JacksonUtil.toJson(defaultNotificationEvents()) : latest.getNotificationEvents())
                .setVisibleUserIds(latest == null ? "[]" : latest.getVisibleUserIds())
                .setDefaultObserverUserIds(latest == null ? "[]" : latest.getDefaultObserverUserIds())
                .setCompatSource(latest == null ? null : latest.getCompatSource());
        draft = versionRepository.save(draft);
        template.setDraftVersionId(draft.getId());
        templateRepository.save(template);
        return summary(template);
    }

    @Transactional
    public WorkOrderViews.TemplateSummary updateDraft(Integer id,
                                                      WorkOrderRequest.Version request,
                                                      User user) {
        WorkOrderTemplate template = requireTemplate(id);
        WorkOrderTemplateVersion draft = template.getDraftVersionId() == null
                ? null : versionRepository.findById(template.getDraftVersionId()).orElse(null);
        if (draft == null) {
            createDraft(id, user);
            template = requireTemplate(id);
            draft = requireVersion(template.getDraftVersionId());
        }
        applyVersion(template, draft, request);
        versionRepository.save(draft);
        template.setName(draft.getName());
        template.setCategory(draft.getCategory());
        template.setDescription(draft.getDescription());
        templateRepository.save(template);
        return summary(template);
    }

    @Transactional
    public WorkOrderViews.TemplateSummary publish(Integer id, User user) {
        WorkOrderTemplate template = requireTemplate(id);
        if (template.getDraftVersionId() == null) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "模板没有可发布的草稿");
        }
        WorkOrderTemplateVersion draft = requireVersion(template.getDraftVersionId());
        validateVersion(template, draft);
        if (draft.getCompatSource() != null) {
            List<WorkOrderTemplateVersion> existing = versionRepository
                    .findByStatusAndCompatSource(
                            WorkOrderEnums.VersionStatus.PUBLISHED, draft.getCompatSource())
                    .stream()
                    .filter(version -> !version.getTemplateId().equals(id))
                    .filter(version -> templateRepository.findById(version.getTemplateId())
                            .map(other -> other.getStatus() == WorkOrderEnums.TemplateStatus.ENABLED
                                    && !Integer.valueOf(1).equals(other.getIsDelete()))
                            .orElse(false))
                    .toList();
            if (!existing.isEmpty()) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "兼容来源 " + draft.getCompatSource().name() + " 已绑定其他已发布模板");
            }
        }
        versionRepository.findByTemplateIdAndStatus(id, WorkOrderEnums.VersionStatus.PUBLISHED)
                .ifPresent(previous -> {
                    previous.setStatus(WorkOrderEnums.VersionStatus.ARCHIVED);
                    versionRepository.save(previous);
                });
        draft.setStatus(WorkOrderEnums.VersionStatus.PUBLISHED);
        draft.setPublishedAt(new java.util.Date());
        draft.setPublishedBy(user == null ? null : user.getId());
        versionRepository.save(draft);
        template.setPublishedVersionId(draft.getId());
        template.setDraftVersionId(null);
        template.setStatus(WorkOrderEnums.TemplateStatus.ENABLED);
        template.setName(draft.getName());
        template.setCategory(draft.getCategory());
        template.setDescription(draft.getDescription());
        templateRepository.save(template);
        return summary(template);
    }

    @Transactional
    public WorkOrderViews.TemplateSummary setEnabled(Integer id, boolean enabled) {
        WorkOrderTemplate template = requireTemplate(id);
        template.setStatus(enabled
                ? WorkOrderEnums.TemplateStatus.ENABLED
                : WorkOrderEnums.TemplateStatus.DISABLED);
        templateRepository.save(template);
        return summary(template);
    }

    @Transactional
    public void delete(Integer id) {
        WorkOrderTemplate template = requireTemplate(id);
        if (template.getPublishedVersionId() != null) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "已发布模板不能删除，请停用模板");
        }
        if (workOrderRepository.countByTemplateIdAndIsDelete(id, 0) > 0) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "模板已有工单记录，不能删除");
        }
        template.setIsDelete(1);
        templateRepository.save(template);
        versionRepository.findByTemplateIdOrderByVersionDesc(id).forEach(version -> {
            version.setIsDelete(1);
            versionRepository.save(version);
        });
    }

    public List<WorkOrderViews.TemplateOption> options(User user,
                                                       WorkOrderAccessService accessService) {
        return templateRepository.findByIsDeleteOrderByUpdateTimeDesc(0).stream()
                .filter(template -> template.getStatus() == WorkOrderEnums.TemplateStatus.ENABLED)
                .filter(template -> template.getPublishedVersionId() != null)
                .map(template -> Map.entry(template, requireVersion(template.getPublishedVersionId())))
                .filter(entry -> accessService.canManage(user)
                        || accessService.canTemplate(user)
                        || visibleTo(entry.getValue(), user))
                .map(entry -> toOption(entry.getKey(), entry.getValue()))
                .toList();
    }

    public NotificationOptionsVo<NotificationSourceOptionVo> notificationSourceOptions() {
        return new NotificationOptionsVo<>(notificationSourceService.options());
    }

    public WorkOrderTemplateVersion requirePublishedForUser(Integer templateId,
                                                            User user,
                                                            WorkOrderAccessService accessService) {
        WorkOrderTemplate template = requireTemplate(templateId);
        if (template.getStatus() != WorkOrderEnums.TemplateStatus.ENABLED
                || template.getPublishedVersionId() == null) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单模板未发布或已停用");
        }
        WorkOrderTemplateVersion version = requireVersion(template.getPublishedVersionId());
        if (!accessService.canManage(user) && !accessService.canTemplate(user)
                && !visibleTo(version, user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        return version;
    }

    public WorkOrderTemplateVersion requireTemplateVersionForTicket(
            WorkOrderTemplateVersion version) {
        return version;
    }

    public WorkOrderTemplateVersion requireVersion(Integer id) {
        return versionRepository.findById(id).orElseThrow(() ->
                new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "模板版本不存在"));
    }

    public WorkOrderTemplate requireTemplate(Integer id) {
        WorkOrderTemplate template = templateRepository.findById(id).orElseThrow(() ->
                new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单模板不存在"));
        if (Integer.valueOf(1).equals(template.getIsDelete())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "工单模板已删除");
        }
        return template;
    }

    public Integer resolvePublishedTemplateId(String templateCode) {
        if (StringUtils.isBlank(templateCode)) {
            return null;
        }
        WorkOrderTemplate template = templateRepository
                .findByCode(templateCode.trim().toLowerCase())
                .orElseThrow(() -> new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "TEMPLATE_NOT_CONFIGURED"));
        if (template.getStatus() != WorkOrderEnums.TemplateStatus.ENABLED
                || template.getPublishedVersionId() == null) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "TEMPLATE_NOT_CONFIGURED");
        }
        return template.getId();
    }

    public boolean visibleTo(WorkOrderTemplateVersion version, User user) {
        List<Integer> visible = integerList(version.getVisibleUserIds());
        return visible.isEmpty() || (user != null && visible.contains(user.getId()));
    }

    private void applyVersion(WorkOrderTemplate template,
                              WorkOrderTemplateVersion draft,
                              WorkOrderRequest.Version request) {
        draft.setName(request.getName().trim());
        draft.setCategory(request.getCategory());
        draft.setDescription(request.getDescription());
        draft.setPriorityOptions(JacksonUtil.toJson(priorities(request)));
        draft.setDefaultPriority(StringUtils.defaultIfBlank(request.getDefaultPriority(), "MEDIUM")
                .toUpperCase());
        draft.setSlaHours(request.getSlaHours() == null ? 0 : request.getSlaHours());
        draft.setFormSchema(schemaService.normalizeFormSchema(request.getFormSchema()));
        draft.setWorkflowNodes(JacksonUtil.toJson(request.getWorkflowNodes()));
        draft.setNotificationEvents(JacksonUtil.toJson(request.getNotificationEvents()));
        draft.setVisibleUserIds(JacksonUtil.toJson(distinctIds(request.getVisibleUserIds())));
        draft.setDefaultObserverUserIds(
                JacksonUtil.toJson(distinctIds(request.getDefaultObserverUserIds())));
        draft.setCompatSource(request.getCompatSource());
        validateVersion(template, draft);
    }

    private void validateVersion(WorkOrderTemplate template, WorkOrderTemplateVersion draft) {
        if (StringUtils.isBlank(draft.getName())) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "模板名称不能为空");
        }
        List<String> priorities = priorities(draft);
        if (priorities.isEmpty()
                || priorities.stream().anyMatch(value -> !WorkOrderConstants.DEFAULT_PRIORITIES.contains(value))) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "优先级只能从 CRITICAL/HIGH/MEDIUM/LOW 中选择");
        }
        if (!priorities.contains(draft.getDefaultPriority())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "默认优先级必须包含在优先级选项中");
        }
        if (draft.getSlaHours() != null && (draft.getSlaHours() < 0 || draft.getSlaHours() > 8760)) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "SLA 小时数必须在 0–8760 之间");
        }
        List<Map<String, Object>> nodes = maps(draft.getWorkflowNodes());
        if (nodes.isEmpty()) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "至少需要配置一个流程节点");
        }
        if (nodes.size() > WorkOrderConstants.MAX_NODES) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "流程节点不能超过 " + WorkOrderConstants.MAX_NODES + " 个");
        }
        Set<String> nodeKeys = new HashSet<>();
        for (int i = 0; i < nodes.size(); i++) {
            Map<String, Object> node = nodes.get(i);
            String nodeKey = String.valueOf(node.get("nodeKey"));
            if (StringUtils.isBlank(nodeKey) || !nodeKeys.add(nodeKey)) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "流程节点编码必须唯一");
            }
            String nodeType = String.valueOf(node.get("nodeType"));
            if (!List.of("APPROVAL", "PROCESS", "REVIEW").contains(nodeType)) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "流程节点类型不合法");
            }
            String assigneeType = String.valueOf(node.get("assigneeType"));
            List<Integer> fixed = integerList(node.get("fixedUserIds"));
            if ("FIXED".equals(assigneeType) && fixed.isEmpty()) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "固定办理节点必须选择至少一个办理人");
            }
            if ("RUNTIME".equals(assigneeType) && !fixed.isEmpty()) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "运行时选择办理人的节点不能固定用户");
            }
            if ("PREVIOUS".equals(String.valueOf(node.get("returnTarget"))) && i == 0) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "第一个流程节点不能退回到上一节点");
            }
            schemaService.normalizeResultSchema(
                    node.get("resultSchema") == null ? null : String.valueOf(node.get("resultSchema")));
            fixed.forEach(userDirectory::requireSelectable);
        }
        schemaService.normalizeFormSchema(draft.getFormSchema());
        List<Map<String, Object>> events = maps(draft.getNotificationEvents());
        for (Map<String, Object> event : events) {
            if (!Boolean.TRUE.equals(event.get("enabled"))) {
                continue;
            }
            Object sourceId = event.get("sourceId");
            if (sourceId == null) {
                throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(),
                        "启用的通知事件必须选择通知源");
            }
            notificationSourceService.requireSource(Integer.valueOf(String.valueOf(sourceId)));
            validateTemplateText(String.valueOf(event.get("titleTemplate")), "通知标题");
            validateTemplateText(String.valueOf(event.get("contentTemplate")), "通知正文");
            linkRenderer.validateTemplate(String.valueOf(event.get("linkTemplate")));
        }
        distinctIds(integerList(draft.getVisibleUserIds())).forEach(userDirectory::requireSelectable);
        distinctIds(integerList(draft.getDefaultObserverUserIds())).forEach(userDirectory::requireSelectable);
    }

    private void validateTemplateText(String text, String label) {
        if (StringUtils.isBlank(text) || "null".equals(text)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), label + "不能为空");
        }
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            if (!WorkOrderConstants.EVENT_VARIABLES.contains(matcher.group(1))) {
                throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        label + "包含未知变量：" + matcher.group(1));
            }
        }
    }

    private WorkOrderViews.TemplateSummary summary(WorkOrderTemplate template) {
        WorkOrderViews.TemplateSummary view = new WorkOrderViews.TemplateSummary();
        view.setId(template.getId());
        view.setCode(template.getCode());
        view.setName(template.getName());
        view.setCategory(template.getCategory());
        view.setDescription(template.getDescription());
        view.setStatus(template.getStatus());
        view.setCreateTime(template.getCreateTime());
        view.setUpdateTime(template.getUpdateTime());
        view.setTicketCount(workOrderRepository.countByTemplateIdAndIsDelete(template.getId(), 0));
        if (template.getPublishedVersionId() != null) {
            view.setPublishedVersion(versionView(requireVersion(template.getPublishedVersionId())));
            view.setCompatSource(view.getPublishedVersion().getCompatSource());
        }
        if (template.getDraftVersionId() != null) {
            view.setDraftVersion(versionView(requireVersion(template.getDraftVersionId())));
            if (view.getCompatSource() == null) {
                view.setCompatSource(view.getDraftVersion().getCompatSource());
            }
        }
        return view;
    }

    private WorkOrderViews.VersionView versionView(WorkOrderTemplateVersion version) {
        WorkOrderViews.VersionView view = new WorkOrderViews.VersionView();
        view.setId(version.getId());
        view.setVersion(version.getVersion());
        view.setStatus(version.getStatus());
        view.setName(version.getName());
        view.setCategory(version.getCategory());
        view.setDescription(version.getDescription());
        view.setPriorityOptions(priorities(version));
        view.setDefaultPriority(version.getDefaultPriority());
        view.setSlaHours(version.getSlaHours());
        view.setFormSchema(version.getFormSchema());
        view.setWorkflowNodes(maps(version.getWorkflowNodes()));
        view.setWorkflowNodesText(version.getWorkflowNodes());
        view.setNotificationEvents(maps(version.getNotificationEvents()));
        view.setNotificationEventsText(version.getNotificationEvents());
        view.setVisibleUserIds(integerList(version.getVisibleUserIds()));
        view.setDefaultObserverUserIds(integerList(version.getDefaultObserverUserIds()));
        view.setCompatSource(version.getCompatSource());
        view.setPublishedAt(version.getPublishedAt());
        view.setPublishedBy(version.getPublishedBy());
        return view;
    }

    private WorkOrderViews.TemplateOption toOption(WorkOrderTemplate template,
                                                   WorkOrderTemplateVersion version) {
        WorkOrderViews.TemplateOption option = new WorkOrderViews.TemplateOption();
        option.setId(template.getId());
        option.setCode(template.getCode());
        option.setName(template.getName());
        option.setVersionId(version.getId());
        option.setVersion(version.getVersion());
        option.setCategory(version.getCategory());
        option.setPriorityOptions(priorities(version));
        option.setDefaultPriority(version.getDefaultPriority());
        option.setSlaHours(version.getSlaHours());
        option.setCompatSource(version.getCompatSource());
        option.setRuntimeNodes(maps(version.getWorkflowNodes()).stream()
                .filter(node -> "RUNTIME".equals(String.valueOf(node.get("assigneeType"))))
                .map(node -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("nodeKey", node.get("nodeKey"));
                    item.put("nodeName", node.get("nodeName"));
                    return item;
                })
                .toList());
        return option;
    }

    private List<String> priorities(WorkOrderRequest.Version request) {
        List<String> values = request.getPriorityOptions() == null
                ? new ArrayList<>() : request.getPriorityOptions();
        if (values.isEmpty()) {
            values = new ArrayList<>(WorkOrderConstants.DEFAULT_PRIORITIES);
        }
        return values.stream()
                .filter(StringUtils::isNotBlank)
                .map(value -> value.trim().toUpperCase())
                .distinct()
                .toList();
    }

    private List<String> priorities(WorkOrderTemplateVersion version) {
        if (StringUtils.isBlank(version.getPriorityOptions())) {
            return WorkOrderConstants.DEFAULT_PRIORITIES;
        }
        return JacksonUtil.toList(version.getPriorityOptions(),
                new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
                });
    }

    private List<Map<String, Object>> maps(String json) {
        if (StringUtils.isBlank(json)) {
            return new ArrayList<>();
        }
        return JacksonUtil.toList(json,
                new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {
                });
    }

    private List<Integer> integerList(String json) {
        if (StringUtils.isBlank(json)) {
            return new ArrayList<>();
        }
        return JacksonUtil.toList(json,
                new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {
                });
    }

    private List<Integer> integerList(Object value) {
        if (value == null) {
            return new ArrayList<>();
        }
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(item -> item != null)
                    .map(item -> Integer.valueOf(String.valueOf(item)))
                    .toList();
        }
        return new ArrayList<>();
    }

    private List<Integer> distinctIds(List<Integer> ids) {
        if (ids == null) {
            return new ArrayList<>();
        }
        return ids.stream()
                .filter(id -> id != null && id > 0)
                .distinct()
                .toList();
    }

    private String defaultFormSchema() {
        return """
                [{"type":"textarea","name":"description","label":"问题描述","required":true,"maxLength":4000}]
                """.trim();
    }

    private List<Map<String, Object>> defaultWorkflowNodes() {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("nodeKey", "process");
        node.put("nodeName", "处理");
        node.put("nodeType", "PROCESS");
        node.put("assigneeType", "RUNTIME");
        node.put("fixedUserIds", List.of());
        node.put("returnTarget", "SELF");
        node.put("allowReject", false);
        node.put("requireComment", true);
        node.put("resultSchema", "");
        return List.of(node);
    }

    private List<Map<String, Object>> defaultNotificationEvents() {
        List<Map<String, Object>> events = new ArrayList<>();
        for (WorkOrderEnums.EventType type : WorkOrderEnums.EventType.values()) {
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("eventType", type.name());
            event.put("enabled", false);
            event.put("sourceId", null);
            event.put("titleTemplate", "{title}");
            event.put("contentTemplate", "工单 {ticket_no} 状态更新为 {status_label}，当前节点：{node_name}");
            event.put("linkTemplate", WorkOrderConstants.DEFAULT_DETAIL_LINK);
            events.add(event);
        }
        return events;
    }
}
