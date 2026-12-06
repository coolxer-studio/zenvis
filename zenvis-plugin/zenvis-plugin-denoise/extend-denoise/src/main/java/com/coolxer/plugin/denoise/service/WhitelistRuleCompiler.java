package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.util.JsonSupport;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 把静态白名单的结构化配置编译为现有条件 DSL。
 */
public final class WhitelistRuleCompiler {

    public static final String SOURCE = "WHITELIST_SOURCE";
    public static final String IP = "WHITELIST_IP";
    public static final String HOST = "WHITELIST_HOST";
    public static final String ACCOUNT = "WHITELIST_ACCOUNT";
    public static final String RULE = "WHITELIST_RULE";
    public static final String EVENT = "WHITELIST_EVENT";
    public static final String FINGERPRINT = "WHITELIST_FINGERPRINT";
    public static final String EVENT_UID = "WHITELIST_EVENT_UID";
    public static final String CUSTOM = "WHITELIST_CUSTOM";

    public static final Set<String> TYPES = new LinkedHashSet<>(List.of(
            SOURCE, IP, HOST, ACCOUNT, RULE, EVENT, FINGERPRINT, EVENT_UID, CUSTOM));

    private static final Set<String> SOURCE_FIELDS = Set.of(
            "source_id", "source_name", "product", "vendor", "log_type");
    private static final Set<String> HOST_FIELDS = Set.of("host_name", "asset_id");
    private static final Set<String> RULE_FIELDS = Set.of(
            "rule_id", "rule_name", "event_id", "category");
    private static final Set<String> EVENT_OPERATORS = Set.of(
            "contains", "prefix", "suffix", "regex");
    private static final int MAX_VALUES = 100;
    private static final int MAX_VALUE_LENGTH = 512;

    private WhitelistRuleCompiler() {
    }

    public static CompiledRule compile(String ruleType, Map<String, Object> ruleConfig, String conditions) {
        String type = normalizeType(ruleType);
        if (!TYPES.contains(type)) {
            throw ApiException.badRequest("不支持的静态白名单类型: " + ruleType);
        }
        if (CUSTOM.equals(type)) {
            String custom = conditions == null ? "" : conditions.trim();
            if (custom.isEmpty()) {
                throw ApiException.badRequest("组合自定义规则必须提供 conditions");
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            if (ruleConfig != null) {
                normalized.putAll(ruleConfig);
            }
            return new CompiledRule(type, JsonSupport.readTree(custom).toString(), normalized,
                    typeLabel(type) + " · 条件 JSON");
        }
        Map<String, Object> config = ruleConfig == null ? Map.of() : ruleConfig;
        return switch (type) {
            case SOURCE -> compileIn(type, config, SOURCE_FIELDS, "日志源");
            case HOST -> compileIn(type, config, HOST_FIELDS, "主机/资产");
            case ACCOUNT -> compileIn(type, accountConfig(config), Set.of("user_name"), "账号");
            case RULE -> compileRule(config);
            case IP -> compileIp(config);
            case EVENT -> compileEvent(config);
            case FINGERPRINT -> compileIdentity(type, config, "fingerprint", "事件指纹");
            case EVENT_UID -> compileIdentity(type, config, "event_uid", "事件UID");
            default -> throw ApiException.badRequest("不支持的静态白名单类型: " + type);
        };
    }

    public static String normalizeType(String ruleType) {
        return ruleType == null ? "" : ruleType.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isWhitelist(String ruleType) {
        return TYPES.contains(normalizeType(ruleType));
    }

    public static String typeLabel(String ruleType) {
        return switch (normalizeType(ruleType)) {
            case SOURCE -> "日志源";
            case IP -> "IP/网段";
            case HOST -> "主机/资产";
            case ACCOUNT -> "账号";
            case RULE -> "检测规则";
            case EVENT -> "事件内容";
            case FINGERPRINT -> "事件指纹";
            case EVENT_UID -> "事件UID";
            case CUSTOM -> "组合自定义";
            default -> "白名单";
        };
    }

    private static CompiledRule compileIn(String type, Map<String, Object> config,
                                          Set<String> allowedFields, String label) {
        String field = field(config, allowedFields);
        List<String> values = values(config);
        boolean ignoreCase = bool(config.get("ignore_case"), false);
        Map<String, Object> leaf = leaf(field, "in", values, ignoreCase);
        Map<String, Object> normalized = normalizedConfig(field, values, ignoreCase);
        return new CompiledRule(type, wrap(leaf), normalized,
                label + " · " + field + " 命中 " + values.size() + " 个值");
    }

    private static CompiledRule compileIp(Map<String, Object> config) {
        String direction = text(config.get("direction"), "src").toLowerCase(Locale.ROOT);
        if (!Set.of("src", "dst", "either").contains(direction)) {
            throw ApiException.badRequest("IP 白名单 direction 只能是 src、dst 或 either");
        }
        List<String> values = new ArrayList<>();
        for (String value : values(config)) {
            values.add(normalizeCidr(value));
        }
        String condition;
        if ("either".equals(direction)) {
            Map<String, Object> src = leaf("src_ip", "cidr", values, false);
            Map<String, Object> dst = leaf("dst_ip", "cidr", values, false);
            List<Map<String, Object>> leaves = List.of(src, dst);
            condition = wrap("OR", leaves);
        } else {
            condition = wrap(leaf("src".equals(direction) ? "src_ip" : "dst_ip",
                    "cidr", values, false));
        }
        Map<String, Object> normalized = normalizedConfig("", values, false);
        normalized.put("direction", direction);
        return new CompiledRule(IP, condition, normalized,
                "IP/网段 · " + directionLabel(direction) + " 命中 " + values.size() + " 个 CIDR");
    }

    private static CompiledRule compileRule(Map<String, Object> config) {
        String field = field(config, RULE_FIELDS);
        List<String> values = values(config);
        boolean ignoreCase = bool(config.get("ignore_case"), false);
        String match = text(config.get("match"), "in").toLowerCase(Locale.ROOT);
        if ("rule_name".equals(field) && "contains".equals(match)) {
            List<Map<String, Object>> leaves = new ArrayList<>();
            for (String value : values) {
                leaves.add(leaf(field, "contains", value, ignoreCase));
            }
            Map<String, Object> normalized = normalizedConfig(field, values, ignoreCase);
            normalized.put("match", "contains");
            return new CompiledRule(RULE, wrap("OR", leaves), normalized,
                    "检测规则 · rule_name 包含 " + values.size() + " 个值");
        }
        if (!"in".equals(match)) {
            throw ApiException.badRequest("检测规则白名单仅支持 in，rule_name 额外支持 contains");
        }
        Map<String, Object> normalized = normalizedConfig(field, values, ignoreCase);
        normalized.put("match", "in");
        return new CompiledRule(RULE, wrap(leaf(field, "in", values, ignoreCase)), normalized,
                "检测规则 · " + field + " 命中 " + values.size() + " 个值");
    }

    private static CompiledRule compileEvent(Map<String, Object> config) {
        String operator = text(config.get("operator"), "contains").toLowerCase(Locale.ROOT);
        if (!EVENT_OPERATORS.contains(operator)) {
            throw ApiException.badRequest("事件内容白名单操作符只能是 contains、prefix、suffix 或 regex");
        }
        List<String> values = values(config);
        boolean ignoreCase = bool(config.get("ignore_case"), false);
        List<Map<String, Object>> leaves = new ArrayList<>();
        for (String value : values) {
            if ("regex".equals(operator) && value.length() > 256) {
                throw ApiException.badRequest("正则表达式不能超过 256 个字符");
            }
            if ("regex".equals(operator)) {
                try {
                    Pattern.compile(value);
                } catch (PatternSyntaxException exception) {
                    throw ApiException.badRequest("非法正则表达式: " + value);
                }
            }
            leaves.add(leaf("message", operator, value, ignoreCase));
        }
        Map<String, Object> normalized = normalizedConfig("message", values, ignoreCase);
        normalized.put("operator", operator);
        return new CompiledRule(EVENT, wrap("OR", leaves), normalized,
                "事件内容 · message " + operator + " " + values.size() + " 个值");
    }

    private static CompiledRule compileIdentity(String type, Map<String, Object> config,
                                                String field, String label) {
        List<String> values = values(config);
        for (String value : values) {
            if (value.length() < 8 || value.length() > 256) {
                throw ApiException.badRequest(label + "匹配值长度必须为 8 到 256 位");
            }
        }
        boolean ignoreCase = bool(config.get("ignore_case"), false);
        String sourceId = text(config.get("source_id"), "");
        if (sourceId.length() > 128) {
            throw ApiException.badRequest("source_id 不能超过 128 位");
        }
        List<Map<String, Object>> leaves = new ArrayList<>();
        leaves.add(leaf(field, "in", values, ignoreCase));
        if (!sourceId.isEmpty()) {
            leaves.add(leaf("source_id", "equal", sourceId, ignoreCase));
        }
        Map<String, Object> normalized = normalizedConfig(field, values, ignoreCase);
        normalized.put("source_id", sourceId);
        return new CompiledRule(type, wrap("AND", leaves), normalized,
                label + " · 命中 " + values.size() + " 个值"
                        + (sourceId.isEmpty() ? "" : "，限定数据源 " + sourceId));
    }

    private static String field(Map<String, Object> config, Set<String> allowed) {
        String field = text(config.get("field"), "");
        if (!allowed.contains(field)) {
            throw ApiException.badRequest("白名单字段只允许: " + String.join(", ", allowed));
        }
        return field;
    }

    private static List<String> values(Map<String, Object> config) {
        Object raw = config.get("values");
        List<String> result = new ArrayList<>();
        if (raw instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                addValue(result, item);
            }
        } else if (raw instanceof String text) {
            for (String item : text.split("[,\\n]")) {
                addValue(result, item);
            }
        }
        if (result.isEmpty()) {
            throw ApiException.badRequest("白名单至少需要 1 个匹配值");
        }
        List<String> unique = new ArrayList<>(new LinkedHashSet<>(result));
        if (unique.size() > MAX_VALUES) {
            throw ApiException.badRequest("白名单最多允许 " + MAX_VALUES + " 个匹配值");
        }
        return unique;
    }

    private static Map<String, Object> accountConfig(Map<String, Object> config) {
        if (config.containsKey("field")) {
            return config;
        }
        Map<String, Object> normalized = new LinkedHashMap<>(config);
        normalized.put("field", "user_name");
        return normalized;
    }

    private static void addValue(List<String> result, Object item) {
        String value = item == null ? "" : String.valueOf(item).trim();
        if (value.isEmpty()) {
            return;
        }
        if (value.length() > MAX_VALUE_LENGTH) {
            throw ApiException.badRequest("单个白名单值不能超过 " + MAX_VALUE_LENGTH + " 个字符");
        }
        result.add(value);
    }

    private static Map<String, Object> leaf(String field, String op, Object value, boolean ignoreCase) {
        Map<String, Object> leaf = new LinkedHashMap<>();
        leaf.put("field", field);
        leaf.put("op", op);
        leaf.put("value", value);
        if (ignoreCase && Set.of("in", "contains", "prefix", "suffix", "regex").contains(op)) {
            leaf.put("ignore_case", true);
        }
        return leaf;
    }

    private static String wrap(Map<String, Object> leaf) {
        return wrap("AND", List.of(leaf));
    }

    private static String wrap(String logic, List<Map<String, Object>> leaves) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("logic", logic);
        root.put("conditions", leaves);
        return JsonSupport.write(root);
    }

    private static Map<String, Object> normalizedConfig(String field, List<String> values,
                                                        boolean ignoreCase) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        if (field != null && !field.isBlank()) {
            normalized.put("field", field);
        }
        normalized.put("values", values);
        normalized.put("ignore_case", ignoreCase);
        return normalized;
    }

    private static String normalizeCidr(String value) {
        String text = value.trim();
        String address = text;
        String prefix = null;
        int slash = text.indexOf('/');
        if (slash >= 0) {
            address = text.substring(0, slash).trim();
            prefix = text.substring(slash + 1).trim();
        }
        byte[] bytes = literalAddress(address);
        int maxPrefix = bytes.length * 8;
        if (prefix == null || prefix.isEmpty()) {
            prefix = String.valueOf(maxPrefix);
        }
        int parsed;
        try {
            parsed = Integer.parseInt(prefix);
        } catch (NumberFormatException exception) {
            throw ApiException.badRequest("非法 CIDR 前缀: " + value);
        }
        if (parsed < 0 || parsed > maxPrefix) {
            throw ApiException.badRequest("CIDR 前缀必须在 0 到 " + maxPrefix + " 之间: " + value);
        }
        return address + "/" + parsed;
    }

    private static byte[] literalAddress(String value) {
        boolean ipv4 = value.matches("\\d{1,3}(\\.\\d{1,3}){3}");
        boolean ipv6 = value.contains(":") && value.matches("[0-9a-fA-F:.]+");
        if (!ipv4 && !ipv6) {
            throw ApiException.badRequest("非法 IP 地址: " + value);
        }
        try {
            return InetAddress.getByName(value).getAddress();
        } catch (UnknownHostException exception) {
            throw ApiException.badRequest("非法 IP 地址: " + value);
        }
    }

    private static boolean bool(Object value, boolean fallback) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return fallback;
    }

    private static String text(Object value, String fallback) {
        String text = value == null ? "" : String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }

    private static String directionLabel(String direction) {
        return switch (direction) {
            case "dst" -> "目的地址";
            case "either" -> "源或目的地址";
            default -> "源地址";
        };
    }

    public record CompiledRule(String ruleType, String conditions,
                               Map<String, Object> ruleConfig, String summary) {
    }
}
