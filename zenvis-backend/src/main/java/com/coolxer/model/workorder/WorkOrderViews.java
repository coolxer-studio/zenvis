package com.coolxer.model.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工单模块响应模型。
 */
public final class WorkOrderViews {

    private WorkOrderViews() {
    }

    @Data
    public static class TemplateSummary {

        private Integer id;
        private String code;
        private String name;
        private String category;
        private String description;
        private WorkOrderEnums.TemplateStatus status;
        private VersionView publishedVersion;
        private VersionView draftVersion;
        private WorkOrderEnums.CompatSource compatSource;
        private long ticketCount;
        private Date createTime;
        private Date updateTime;
    }

    @Data
    public static class VersionView {

        private Integer id;
        private Integer version;
        private WorkOrderEnums.VersionStatus status;
        private String name;
        private String category;
        private String description;
        private List<String> priorityOptions = new ArrayList<>();
        private String defaultPriority;
        private Integer slaHours;
        private String formSchema;
        private List<Map<String, Object>> workflowNodes = new ArrayList<>();
        private String workflowNodesText;
        private List<Map<String, Object>> notificationEvents = new ArrayList<>();
        private String notificationEventsText;
        private List<Integer> visibleUserIds = new ArrayList<>();
        private List<Integer> defaultObserverUserIds = new ArrayList<>();
        private WorkOrderEnums.CompatSource compatSource;
        private Date publishedAt;
        private Integer publishedBy;
    }

    @Data
    public static class TemplateOption {

        private Integer id;
        private String code;
        private String name;
        private Integer versionId;
        private Integer version;
        private String category;
        private List<String> priorityOptions = new ArrayList<>();
        private String defaultPriority;
        private Integer slaHours;
        private List<Map<String, Object>> runtimeNodes = new ArrayList<>();
        private WorkOrderEnums.CompatSource compatSource;
    }

    @Data
    public static class ListItem {

        private Integer id;
        private String code;
        private String title;
        private Integer templateId;
        private String templateCode;
        private String templateName;
        private String priority;
        private WorkOrderEnums.Status status;
        private String statusLabel;
        private String currentNodeKey;
        private String currentNodeName;
        private WorkOrderEnums.NodeType currentNodeType;
        private Integer applicantId;
        private String applicantName;
        private String source;
        private String externalRef;
        private WorkOrderEnums.Origin origin;
        private WorkOrderEnums.CompatSource compatSource;
        private Date dueAt;
        private boolean overdue;
        private Date submittedAt;
        private Date completedAt;
        private Date cancelledAt;
        private Date createTime;
        private Date updateTime;
        private Long lockVersion;
        private boolean canCancel;
        private boolean canTransfer;
    }

    @Data
    public static class Detail {

        private ListItem ticket;
        private Map<String, Object> formData = new LinkedHashMap<>();
        private Map<String, Object> templateSnapshot = new LinkedHashMap<>();
        private Map<String, List<Integer>> assigneeSelections = new LinkedHashMap<>();
        private List<UserOption> observers = new ArrayList<>();
        private List<TaskView> tasks = new ArrayList<>();
        private TaskView currentTask;
        private List<ActionView> actions = new ArrayList<>();
        private List<AttachmentView> attachments = new ArrayList<>();
        private SubmissionView submission;
        private List<FlowNode> flow = new ArrayList<>();
        private List<String> availableActions = new ArrayList<>();
        private boolean canStart;
        private boolean canApprove;
        private boolean canComplete;
        private boolean canReturn;
        private boolean canReject;
        private boolean canCancel;
        private boolean canTransfer;
        private boolean canComment;
    }

    @Data
    public static class SubmissionView {

        private String comment;
        private Date submittedAt;
        private List<AttachmentView> attachments = new ArrayList<>();
    }

    @Data
    public static class TaskView {

        private Integer id;
        private String nodeKey;
        private String nodeName;
        private WorkOrderEnums.NodeType nodeType;
        private Integer nodeIndex;
        private Integer attempt;
        private WorkOrderEnums.TaskStatus status;
        private WorkOrderEnums.AssigneeType assigneeType;
        private String resultSchema;
        private Boolean requireComment;
        private Map<String, Object> resultData = new LinkedHashMap<>();
        private WorkOrderEnums.Decision decision;
        private String comment;
        private Integer handlerId;
        private String handlerName;
        private String handlerEmail;
        private List<UserOption> assignees = new ArrayList<>();
        private String assigneeNames;
        private Date activatedAt;
        private Date completedAt;
        private Date createTime;
    }

    @Data
    public static class ActionView {

        private Integer id;
        private Integer taskId;
        private WorkOrderEnums.ActionType actionType;
        private WorkOrderEnums.Status fromStatus;
        private WorkOrderEnums.Status toStatus;
        private Integer operatorId;
        private String operatorName;
        private String operatorEmail;
        private String comment;
        private Map<String, Object> resultData = new LinkedHashMap<>();
        private List<UserOption> transferUsers = new ArrayList<>();
        private List<AttachmentView> attachments = new ArrayList<>();
        private Date createTime;
    }

    @Data
    public static class AttachmentView {

        private Integer id;
        private Integer attachmentId;
        private Integer actionId;
        private String fileName;
        private String contentType;
        private Long fileSize;
        private Integer uploaderId;
        private String uploaderName;
        private String downloadUrl;
        private Date createTime;
    }

    @Data
    public static class FlowNode {

        private String key;
        private String title;
        private String kind;
        private String kindLabel;
        private String status;
        private String statusLabel;
        private String tone;
        private Integer nodeIndex;
        private boolean current;
        private String assigneeNames;
        private String handlerName;
        private String decision;
        private String decisionLabel;
        private String comment;
        private Date time;
        private List<FlowAttempt> attempts = new ArrayList<>();
        private List<FlowEvent> events = new ArrayList<>();
        private List<AttachmentView> attachments = new ArrayList<>();
    }

    @Data
    public static class FlowAttempt {

        private Integer id;
        private Integer attempt;
        private String status;
        private String statusLabel;
        private String tone;
        private String assigneeNames;
        private String handlerName;
        private String decision;
        private String decisionLabel;
        private String comment;
        private Date time;
    }

    @Data
    public static class FlowEvent {

        private Integer id;
        private WorkOrderEnums.ActionType actionType;
        private String actionLabel;
        private Integer operatorId;
        private String operatorName;
        private String comment;
        private Date createTime;
        private List<AttachmentView> attachments = new ArrayList<>();
    }

    @Data
    public static class UserOption {

        private Integer id;
        private String name;
        private String email;
    }

    @Data
    public static class Statistics {

        private long draft;
        private long pending;
        private long processing;
        private long completed;
        private long rejected;
        private long cancelled;
        private long todo;
        private long overdue;
        private long appliedInProgress;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateResult {

        private boolean created;
        private Detail ticket;
    }

    @Data
    public static class CompatResult {

        private boolean created;
        private Integer id;
        private String ticketNo;
        private String status;
        private String legacyStatus;
    }
}
