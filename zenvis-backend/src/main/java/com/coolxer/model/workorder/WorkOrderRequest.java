package com.coolxer.model.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.model.base.dto.PageDto;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工单模块请求模型。
 */
public final class WorkOrderRequest {

    private WorkOrderRequest() {
    }

    @Data
    public static class Template {

        @NotBlank(message = "模板编码不能为空")
        @Size(max = 64, message = "模板编码不能超过64个字符")
        private String code;

        @NotBlank(message = "模板名称不能为空")
        @Size(max = 120, message = "模板名称不能超过120个字符")
        private String name;

        @Size(max = 64, message = "模板分类不能超过64个字符")
        private String category;

        @Size(max = 1000, message = "模板描述不能超过1000个字符")
        private String description;
    }

    @Data
    public static class TemplateSearch extends PageDto {

        private String keyword;

        private WorkOrderEnums.TemplateStatus status;
    }

    @Data
    public static class Version {

        @NotBlank(message = "版本名称不能为空")
        @Size(max = 120, message = "版本名称不能超过120个字符")
        private String name;

        @Size(max = 64, message = "模板分类不能超过64个字符")
        private String category;

        @Size(max = 1000, message = "模板描述不能超过1000个字符")
        private String description;

        private List<String> priorityOptions = new ArrayList<>();

        private String defaultPriority = "MEDIUM";

        private Integer slaHours = 0;

        private String formSchema;

        private List<Node> workflowNodes = new ArrayList<>();

        private List<NotificationEvent> notificationEvents = new ArrayList<>();

        private List<Integer> visibleUserIds = new ArrayList<>();

        private List<Integer> defaultObserverUserIds = new ArrayList<>();

        private WorkOrderEnums.CompatSource compatSource;
    }

    @Data
    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    public static class Node {

        @NotBlank(message = "节点编码不能为空")
        private String nodeKey;

        @NotBlank(message = "节点名称不能为空")
        private String nodeName;

        @NotNull(message = "节点类型不能为空")
        private WorkOrderEnums.NodeType nodeType;

        @NotNull(message = "办理人类型不能为空")
        private WorkOrderEnums.AssigneeType assigneeType;

        private List<Integer> fixedUserIds = new ArrayList<>();

        private WorkOrderEnums.ReturnTarget returnTarget = WorkOrderEnums.ReturnTarget.PREVIOUS;

        private Boolean allowReject = true;

        private Boolean requireComment = false;

        private String resultSchema;
    }

    @Data
    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    public static class NotificationEvent {

        @NotNull(message = "通知事件不能为空")
        private WorkOrderEnums.EventType eventType;

        private Boolean enabled = false;

        private Integer sourceId;

        private String titleTemplate;

        private String contentTemplate;

        private String linkTemplate;
    }

    @Data
    public static class Create {

        @NotNull(message = "工单模板不能为空")
        private Integer templateId;

        @NotBlank(message = "工单标题不能为空")
        @Size(max = 200, message = "工单标题不能超过200个字符")
        private String title;

        private String priority;

        private Date dueAt;

        private Map<String, Object> formData = new LinkedHashMap<>();

        private List<Integer> observerUserIds = new ArrayList<>();

        private Map<String, List<Integer>> assigneeSelections = new LinkedHashMap<>();

        private List<Integer> attachmentIds = new ArrayList<>();

        private Boolean submitAfterCreate = false;

        private String source;

        private String externalRef;
    }

    @Data
    public static class Submit {

        private String comment;

        private Date dueAt;

        private Map<String, List<Integer>> assigneeSelections = new LinkedHashMap<>();

        private List<Integer> attachmentIds = new ArrayList<>();
    }

    @Data
    public static class Action {

        @NotNull(message = "工单动作不能为空")
        private WorkOrderEnums.ActionType action;

        @Size(max = 4000, message = "办理意见不能超过4000个字符")
        private String comment;

        private Map<String, Object> resultData = new LinkedHashMap<>();

        private List<Integer> transferUserIds = new ArrayList<>();

        @NotNull(message = "工单版本不能为空")
        private Long expectedVersion;

        private List<Integer> attachmentIds = new ArrayList<>();
    }

    @Data
    public static class Cancel {

        @Size(max = 4000, message = "取消原因不能超过4000个字符")
        private String comment;

        @NotNull(message = "工单版本不能为空")
        private Long expectedVersion;
    }

    @Data
    public static class Search extends PageDto {

        private String scope = "TODO";

        private WorkOrderEnums.Status status;

        private Integer templateId;

        private String priority;

        private Integer applicantId;

        private Integer assigneeId;

        private Boolean overdue;

        private String keyword;

        private Date startTime;

        private Date endTime;
    }

    @Data
    public static class CompatOneSoc {

        @NotNull(message = "申请人不能为空")
        private Integer applicantUserId;

        private String templateCode;

        @NotBlank(message = "幂等键不能为空")
        private String idempotencyKey;

        @NotBlank(message = "工单标题不能为空")
        private String title;

        private String source;

        private String category;

        private String priority;

        private String description;

        private Integer assigneeId;

        private String dueAt;

        private String externalRef;
    }

    @Data
    public static class CompatBtw {

        @NotNull(message = "申请人不能为空")
        private Integer applicantUserId;

        private String templateCode;

        @NotBlank(message = "幂等键不能为空")
        private String idempotencyKey;

        private String analysisId;

        private String analysisStatus;

        private String inputMode;

        private String windowStart;

        private String windowEnd;

        @NotBlank(message = "工单标题不能为空")
        private String title;

        private String submissionReason;

        private String riskLevel;

        private Integer confidence;

        private Integer singlePointScore;

        private Integer associationScore;

        private Integer comprehensiveScore;

        private String summary;

        private List<Map<String, Object>> eventRefs = new ArrayList<>();

        private List<String> keyFindings = new ArrayList<>();

        private List<String> evidenceRefs = new ArrayList<>();

        private List<String> recommendations = new ArrayList<>();

        private Map<String, Object> coverage = new LinkedHashMap<>();

        private String externalRef;
    }
}
