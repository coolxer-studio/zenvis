package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@Component
public class ConditionEvaluator {

    private static final int MAX_DEPTH = 3;
    private static final int MAX_CONDITIONS = 50;
    private static final int MAX_REGEX_LENGTH = 256;
    private static final Set<String> LOGIC = Set.of("AND", "OR");
    private static final Set<String> OPERATORS = Set.of(
            "equal", "notequal", "in", "notin", "contains", "prefix", "suffix",
            "regex", "cidr", "gt", "gte", "lt", "lte", "exists");
    private static final Pattern NESTED_QUANTIFIER = Pattern.compile(
            "\\([^()]*[+*?}][^()]*\\)\\s*(?:[+*?]|\\{\\d)");
    private static final Set<String> STRING_FIELDS = Set.of(
            "event_uid", "source_id", "source_name", "product", "vendor", "log_type",
            "event_id", "event_time", "received_at", "severity", "category", "rule_id",
            "rule_name", "attack_stage", "src_ip", "dst_ip", "user_name", "host_name",
            "asset_id", "asset_criticality", "action", "outcome", "handling_status", "message",
            "fingerprint");
    private static final Set<String> NUMERIC_FIELDS = Set.of("src_port", "dst_port", "confidence");
    private static final Set<String> IP_FIELDS = Set.of("src_ip", "dst_ip");
    private static final DateTimeFormatter CH_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final Map<String, JsonNode> conditionCache = new ConcurrentHashMap<>();
    private final Set<String> validatedConditions = ConcurrentHashMap.newKeySet();
    private final Map<String, Pattern> patternCache = new ConcurrentHashMap<>();

    public void validate(String conditions) {
        if (conditions == null || conditions.isBlank()) {
            throw new IllegalArgumentException("条件不能为空");
        }
        if (validatedConditions.contains(conditions)) {
            return;
        }
        JsonNode root = conditionTree(conditions);
        if (root == null || root.isNull() || root.isMissingNode() || root.isEmpty()) {
            throw new IllegalArgumentException("条件不能为空");
        }
        Counter counter = new Counter();
        validateNode(root, 1, counter);
        validatedConditions.add(conditions);
    }

    public boolean match(String conditions, RawEvent event) {
        return match(conditions, event, Map.of());
    }

    public boolean match(String conditions, RawEvent event, Map<String, Object> extraFields) {
        if (conditions == null || conditions.isBlank()) {
            return true;
        }
        validate(conditions);
        return evaluate(conditionTree(conditions), event, extraFields == null ? Map.of() : extraFields);
    }

    private JsonNode conditionTree(String conditions) {
        return conditionCache.computeIfAbsent(conditions, JsonSupport::readTree);
    }

    private void validateNode(JsonNode node, int depth, Counter counter) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("条件嵌套最多 " + MAX_DEPTH + " 层");
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("条件节点必须是对象");
        }
        if (node.has("conditions")) {
            String logic = node.path("logic").asText("AND").toUpperCase(Locale.ROOT);
            if (!LOGIC.contains(logic)) {
                throw new IllegalArgumentException("条件逻辑只允许 AND 或 OR");
            }
            JsonNode children = node.get("conditions");
            if (!children.isArray() || children.isEmpty()) {
                throw new IllegalArgumentException("条件组必须包含子条件");
            }
            for (JsonNode child : children) {
                validateNode(child, depth + 1, counter);
            }
            return;
        }
        counter.value++;
        if (counter.value > MAX_CONDITIONS) {
            throw new IllegalArgumentException("单条规则最多 " + MAX_CONDITIONS + " 个条件");
        }
        String field = node.path("field").asText("").trim();
        if (!STRING_FIELDS.contains(field) && !NUMERIC_FIELDS.contains(field)) {
            throw new IllegalArgumentException("不支持的规则字段: " + field);
        }
        String op = node.path("op").asText("").trim().toLowerCase(Locale.ROOT);
        if (!OPERATORS.contains(op)) {
            throw new IllegalArgumentException("不支持的规则操作符: " + op);
        }
        if ("cidr".equals(op) && !IP_FIELDS.contains(field)) {
            throw new IllegalArgumentException("cidr 只允许用于 src_ip 或 dst_ip");
        }
        if ("regex".equals(op)) {
            String pattern = node.path("value").asText("");
            validateRegex(pattern);
        }
        if (Set.of("in", "notin").contains(op)) {
            JsonNode value = node.get("value");
            if (value == null || !value.isArray() || value.isEmpty() || value.size() > 100) {
                throw new IllegalArgumentException(op + " 需要 1–100 个值");
            }
        }
        if ("exists".equals(op) && !node.path("value").isBoolean()) {
            throw new IllegalArgumentException("exists 的值必须是布尔值");
        }
    }

    private boolean evaluate(JsonNode node, RawEvent event, Map<String, Object> extraFields) {
        if (node.has("conditions")) {
            String logic = node.path("logic").asText("AND").toUpperCase(Locale.ROOT);
            boolean result = "AND".equals(logic);
            for (JsonNode child : node.get("conditions")) {
                boolean childResult = evaluate(child, event, extraFields);
                if ("AND".equals(logic)) {
                    result = result && childResult;
                    if (!result) {
                        return false;
                    }
                } else {
                    result = result || childResult;
                    if (result) {
                        return true;
                    }
                }
            }
            return result;
        }
        String field = node.path("field").asText("");
        String op = node.path("op").asText("").toLowerCase(Locale.ROOT);
        boolean ignoreCase = node.path("ignore_case").asBoolean(false);
        if ("exists".equals(op)) {
            Object fieldValue = value(field, event, extraFields);
            boolean exists = fieldValue != null && !String.valueOf(fieldValue).isBlank();
            return exists == node.path("value").asBoolean();
        }
        Object actual = value(field, event, extraFields);
        if (actual == null) {
            return false;
        }
        JsonNode expected = node.get("value");
        return switch (op) {
            case "equal" -> compareEquals(actual, expected, ignoreCase);
            case "notequal" -> !compareEquals(actual, expected, ignoreCase);
            case "in" -> in(actual, expected, ignoreCase);
            case "notin" -> !in(actual, expected, ignoreCase);
            case "contains" -> normalizedText(actual, ignoreCase).contains(text(expected, ignoreCase));
            case "prefix" -> normalizedText(actual, ignoreCase).startsWith(text(expected, ignoreCase));
            case "suffix" -> normalizedText(actual, ignoreCase).endsWith(text(expected, ignoreCase));
            case "regex" -> regex(actual, expected == null ? "" : expected.asText(""), ignoreCase);
            case "cidr" -> cidr(actual, expected);
            case "gt" -> compareOrder(actual, expected) > 0;
            case "gte" -> compareOrder(actual, expected) >= 0;
            case "lt" -> compareOrder(actual, expected) < 0;
            case "lte" -> compareOrder(actual, expected) <= 0;
            default -> false;
        };
    }

    private Object value(String field, RawEvent event, Map<String, Object> extraFields) {
        if (extraFields.containsKey(field)) {
            return extraFields.get(field);
        }
        return event.value(field);
    }

    private boolean compareEquals(Object actual, JsonNode expected, boolean ignoreCase) {
        return normalizedText(actual, ignoreCase).equals(text(expected, ignoreCase));
    }

    private boolean in(Object actual, JsonNode expected, boolean ignoreCase) {
        if (expected == null || !expected.isArray()) {
            return false;
        }
        for (JsonNode item : expected) {
            if (normalizedText(actual, ignoreCase).equals(text(item, ignoreCase))) {
                return true;
            }
        }
        return false;
    }

    private boolean regex(Object actual, String pattern, boolean ignoreCase) {
        validateRegex(pattern);
        int flags = ignoreCase ? Pattern.CASE_INSENSITIVE : 0;
        Pattern compiled = patternCache.computeIfAbsent(pattern + '\u0000' + flags,
                key -> Pattern.compile(pattern, flags));
        return compiled.matcher(text(actual)).find();
    }

    private boolean cidr(Object actual, JsonNode expected) {
        List<String> cidrs = new ArrayList<>();
        if (expected == null) {
            return false;
        }
        if (expected.isArray()) {
            expected.forEach(node -> cidrs.add(node.asText("")));
        } else {
            cidrs.add(expected.asText(""));
        }
        for (String cidr : cidrs) {
            if (cidrContains(cidr, text(actual))) {
                return true;
            }
        }
        return false;
    }

    private int compareOrder(Object actual, JsonNode expected) {
        if (actual instanceof Number || expected != null && expected.isNumber()) {
            return Double.compare(number(actual), expected == null ? 0 : expected.asDouble());
        }
        Instant left = time(actual);
        Instant right = expected == null ? Instant.EPOCH : time(expected.asText(""));
        return left.compareTo(right);
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String text(JsonNode value, boolean ignoreCase) {
        String text = value == null ? "" : (value.isTextual() ? value.asText() : value.toString());
        return ignoreCase ? text.toLowerCase(Locale.ROOT) : text;
    }

    private String normalizedText(Object value, boolean ignoreCase) {
        String text = text(value);
        return ignoreCase ? text.toLowerCase(Locale.ROOT) : text;
    }

    private double number(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private Instant time(Object value) {
        String text = String.valueOf(value);
        try {
            return Instant.parse(text);
        } catch (RuntimeException ignored) {
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (RuntimeException ignored) {
        }
        try {
            return LocalDateTime.parse(text, CH_TIME).toInstant(ZoneOffset.UTC);
        } catch (RuntimeException ignored) {
        }
        try {
            return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC);
        } catch (RuntimeException ignored) {
            return Instant.EPOCH;
        }
    }

    private boolean cidrContains(String cidr, String candidate) {
        try {
            String[] parts = cidr.split("/", -1);
            if (parts.length != 2) {
                return false;
            }
            InetAddress network = literalAddress(parts[0]);
            InetAddress address = literalAddress(candidate);
            int prefix = Integer.parseInt(parts[1]);
            byte[] left = network.getAddress();
            byte[] right = address.getAddress();
            if (left.length != right.length || prefix < 0 || prefix > left.length * 8) {
                return false;
            }
            int fullBytes = prefix / 8;
            int remaining = prefix % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (left[i] != right[i]) {
                    return false;
                }
            }
            if (remaining > 0) {
                int mask = 0xff << (8 - remaining);
                return (left[fullBytes] & mask) == (right[fullBytes] & mask);
            }
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    private InetAddress literalAddress(String value) throws UnknownHostException {
        if (value == null || value.isBlank() || !value.matches("[0-9a-fA-F:.]+")) {
            throw new UnknownHostException("not an IP literal");
        }
        return InetAddress.getByName(value);
    }

    private void validateRegex(String pattern) {
        if (pattern == null || pattern.isBlank()) {
            throw new IllegalArgumentException("正则不能为空");
        }
        if (pattern.length() > MAX_REGEX_LENGTH) {
            throw new IllegalArgumentException("正则最长 " + MAX_REGEX_LENGTH + " 个字符");
        }
        if (pattern.contains("(?=") || pattern.contains("(?!")
                || pattern.contains("(?<=") || pattern.contains("(?<!")
                || pattern.contains("(?>")
                || pattern.matches(".*\\\\[0-9].*")
                || pattern.contains("\\k<")
                || NESTED_QUANTIFIER.matcher(pattern).find()
                || pattern.matches(".*\\}\\s*[+*?{].*")) {
            throw new IllegalArgumentException("正则包含不支持的环视、反向引用或嵌套量词");
        }
        try {
            Pattern.compile(pattern);
        } catch (PatternSyntaxException exception) {
            throw new IllegalArgumentException("正则语法错误: " + exception.getDescription());
        }
    }

    private static final class Counter {
        private int value;
    }
}
