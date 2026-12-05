package com.coolxer.commons.constant;

import java.util.List;

/**
 * 工单模块常量。
 */
public final class WorkOrderConstants {

    private WorkOrderConstants() {
    }

    public static final String MENU_PARENT_NAME = "工单管理";
    public static final String MENU_PARENT_ROUTE = "work-order";
    public static final String MENU_WORKBENCH_NAME = "工作台";
    public static final String MENU_WORKBENCH_PARAMS = "work-order-workbench";
    public static final String MENU_MANAGE_NAME = "工单列表";
    public static final String MENU_MANAGE_PARAMS = "work-order-manage";
    public static final String MENU_TEMPLATE_NAME = "模板与流程";
    public static final String MENU_TEMPLATE_PARAMS = "work-order-template";
    public static final String DETAIL_PAGE_PARAMS = "work-order-detail";

    public static final String DEFAULT_DETAIL_LINK =
            "/#/service/low-code-page/work-order-detail?ticket_id={ticket_id}";
    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_SCHEMA_BYTES = 262144;
    public static final int MAX_RESULT_SCHEMA_BYTES = 131072;
    public static final int MAX_FORM_DATA_BYTES = 262144;
    public static final int MAX_RESULT_DATA_BYTES = 65536;
    public static final int MAX_FIELDS = 80;
    public static final int MAX_NODES = 20;
    public static final int MAX_OBSERVERS = 50;
    public static final int MAX_IDEMPOTENCY_KEY = 128;
    public static final int MAX_ATTACHMENTS = 20;
    public static final long MAX_ATTACHMENT_SIZE = 20L * 1024L * 1024L;
    public static final int TEMP_ATTACHMENT_WORK_ORDER_ID = 0;

    public static final List<String> DEFAULT_PRIORITIES =
            List.of("CRITICAL", "HIGH", "MEDIUM", "LOW");
    public static final List<String> DEFAULT_ATTACHMENT_EXTENSIONS = List.of(
            "png", "jpg", "jpeg", "gif", "webp", "pdf", "txt", "csv", "log",
            "json", "xlsx", "xls", "docx", "doc", "zip");

    public static final List<String> EVENT_VARIABLES = List.of(
            "ticket_id", "ticket_no", "title", "template_name", "status", "status_label",
            "node_name", "applicant_name", "operator_name", "comment", "priority",
            "priority_label", "due_at", "assignee_names", "detail_url");
}
