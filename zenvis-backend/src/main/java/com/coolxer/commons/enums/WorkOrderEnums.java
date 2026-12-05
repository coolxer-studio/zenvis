package com.coolxer.commons.enums;

/**
 * 工单领域枚举。
 */
public final class WorkOrderEnums {

    private WorkOrderEnums() {
    }

    public enum TemplateStatus {
        ENABLED,
        DISABLED
    }

    public enum VersionStatus {
        DRAFT,
        PUBLISHED,
        ARCHIVED
    }

    public enum Status {
        DRAFT,
        PENDING,
        PROCESSING,
        COMPLETED,
        REJECTED,
        CANCELLED
    }

    public enum TaskStatus {
        PENDING,
        PROCESSING,
        COMPLETED,
        CANCELLED
    }

    public enum NodeType {
        APPROVAL,
        PROCESS,
        REVIEW
    }

    public enum AssigneeType {
        FIXED,
        RUNTIME
    }

    public enum ReturnTarget {
        SELF,
        PREVIOUS
    }

    public enum ActionType {
        CREATE,
        SUBMIT,
        START,
        APPROVE,
        COMPLETE,
        RETURN,
        REJECT,
        TRANSFER,
        COMMENT,
        CANCEL,
        ATTACHMENT_ADD,
        ATTACHMENT_DELETE
    }

    public enum Decision {
        APPROVE,
        COMPLETE,
        RETURN,
        REJECT,
        CANCEL
    }

    public enum EventType {
        SUBMITTED,
        TASK_ASSIGNED,
        APPROVED,
        RETURNED,
        REJECTED,
        COMPLETED,
        CANCELLED
    }

    public enum Origin {
        WEB,
        MCP,
        API,
        COMPAT
    }

    public enum CompatSource {
        ONESOC,
        BTW
    }

    public enum ParticipantRole {
        APPLICANT,
        ASSIGNEE,
        REVIEWER,
        OBSERVER
    }
}
