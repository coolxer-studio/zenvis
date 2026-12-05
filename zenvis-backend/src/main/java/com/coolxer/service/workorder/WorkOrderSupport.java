package com.coolxer.service.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.utils.JacksonUtil;
import org.apache.commons.lang3.StringUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 工单字段映射和模板渲染工具。
 */
public final class WorkOrderSupport {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z_][A-Za-z0-9_]*)}");

    private WorkOrderSupport() {
    }

    public static String statusLabel(WorkOrderEnums.Status status,
                                     WorkOrderEnums.NodeType nodeType) {
        if (status == null) {
            return "-";
        }
        return switch (status) {
            case DRAFT -> "草稿";
            case PENDING -> nodeType == WorkOrderEnums.NodeType.APPROVAL ? "待审批"
                    : nodeType == WorkOrderEnums.NodeType.REVIEW ? "待复核" : "待处理";
            case PROCESSING -> "处理中";
            case COMPLETED -> "已完成";
            case REJECTED -> "已拒绝";
            case CANCELLED -> "已取消";
        };
    }

    public static String priorityLabel(String priority) {
        if (StringUtils.isBlank(priority)) {
            return "-";
        }
        return switch (priority.toUpperCase()) {
            case "CRITICAL" -> "紧急";
            case "HIGH" -> "高";
            case "MEDIUM" -> "中";
            case "LOW" -> "低";
            default -> priority;
        };
    }

    public static String date(Date date) {
        if (date == null) {
            return "";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }

    public static Map<String, Object> map(String json) {
        if (StringUtils.isBlank(json)) {
            return new LinkedHashMap<>();
        }
        return JacksonUtil.toMap(json,
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                });
    }

    public static List<Map<String, Object>> maps(String json) {
        if (StringUtils.isBlank(json)) {
            return new ArrayList<>();
        }
        return JacksonUtil.toList(json,
                new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {
                });
    }

    public static List<Integer> integers(String json) {
        if (StringUtils.isBlank(json)) {
            return new ArrayList<>();
        }
        return JacksonUtil.toList(json,
                new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {
                }).stream().filter(item -> item != null).distinct().toList();
    }

    public static List<Integer> integers(Object value) {
        if (value == null) {
            return new ArrayList<>();
        }
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(item -> item != null)
                    .map(item -> Integer.valueOf(String.valueOf(item)))
                    .distinct()
                    .toList();
        }
        return new ArrayList<>();
    }

    public static Map<String, List<Integer>> assigneeSelections(String json) {
        Map<String, List<Integer>> result = new LinkedHashMap<>();
        if (StringUtils.isBlank(json)) {
            return result;
        }
        JacksonUtil.toMap(json,
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                }).forEach((key, value) ->
                result.put(key, integers(value)));
        return result;
    }

    public static String render(String template, Map<String, String> variables) {
        if (StringUtils.isBlank(template)) {
            return "";
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuffer rendered = new StringBuffer();
        while (matcher.find()) {
            String value = variables.getOrDefault(matcher.group(1), "");
            matcher.appendReplacement(rendered, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(rendered);
        return rendered.toString();
    }

    public static String upper(String value) {
        return value == null ? null : value.trim().toUpperCase();
    }
}
