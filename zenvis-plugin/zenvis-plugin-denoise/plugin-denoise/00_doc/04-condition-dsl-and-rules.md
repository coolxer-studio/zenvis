# 条件 DSL 与规则

## 1. 条件结构

条件是一棵 AND/OR 嵌套 JSON：

```json
{
  "logic": "AND",
  "conditions": [
    {"field": "severity", "op": "in", "value": ["HIGH", "CRITICAL"]},
    {
      "logic": "OR",
      "conditions": [
        {"field": "src_ip", "op": "cidr", "value": "203.0.113.0/24"},
        {"field": "dst_port", "op": "equal", "value": 3389}
      ]
    }
  ]
}
```

限制：

- 最大深度 3 层。
- 叶子条件最多 50 个。
- `logic` 只能是 `AND` 或 `OR`。
- 字段只能来自白名单注册表。
- 不允许 SQL、脚本、表达式执行或外部 URL。

## 2. 字段白名单

条件字段：

```text
event_uid, source_id, source_name, product, vendor, log_type, event_id,
event_time, received_at, severity, category, rule_id, rule_name,
attack_stage, src_ip, src_port, dst_ip, dst_port, user_name, host_name,
asset_id, asset_criticality, action, outcome, handling_status, confidence, message
```

动态 `group_by` 字段：

```text
source_id, source_name, product, vendor, log_type, event_id, severity,
category, rule_id, rule_name, attack_stage, src_ip, dst_ip, user_name,
host_name, asset_id, asset_criticality, action, outcome
```

`labels` 与 `ext` 首版不参与匹配。

## 3. 操作符

| 操作符 | 说明 | 约束 |
| --- | --- | --- |
| `equal` / `notequal` | 字符串或数值相等 | 可选 `ignore_case` |
| `in` / `notin` | 值集合 | 1–100 个值 |
| `contains` | 包含子串 | 字符串 |
| `prefix` / `suffix` | 前缀/后缀 | 字符串 |
| `regex` | 正则包含匹配 | 最长 256；禁止环视、反向引用、嵌套量词 |
| `cidr` | IP 网段匹配 | 只允许 `src_ip` / `dst_ip`；支持 IPv4/IPv6 |
| `gt` / `gte` / `lt` / `lte` | 数值或时间比较 | 数值字段或时间字段 |
| `exists` | 值是否存在 | `value` 必须为布尔 |

字符串默认大小写敏感；设置 `"ignore_case": true` 后忽略大小写。

合法：

```json
{"field": "message", "op": "regex", "value": "^SQL\\s+injection"}
```

非法：

```json
{"field": "message", "op": "regex", "value": "(?=SQL)SQL"}
{"field": "message", "op": "regex", "value": "(SQL)\\1"}
{"field": "message", "op": "regex", "value": "(SQL+)+detected"}
{"field": "user_name", "op": "cidr", "value": "203.0.113.0/24"}
```

## 4. 静态白名单

静态层只做白名单过滤，不产生强制升级。固定评估顺序：

1. **白名单规则**：9 类结构化白名单或组合自定义规则命中，包含事件指纹与事件UID。
2. **上游已处理状态**：`HANDLED`、`CLOSED`、`FALSE_POSITIVE`、`IGNORED`。
3. **保留**：以上均未命中时决策为 `KEPT`。

白名单统一按 `priority` 升序、再按规则 `id` 升序评估，首个命中生效。所有静态规则均支持
TTL、永久有效和可审计撤销；撤销、停用或过期的规则不参与匹配。

### 4.1 白名单类型

| 界面类型 | `rule_type` | 结构化字段 | 匹配方式 |
| --- | --- | --- | --- |
| 日志源 | `WHITELIST_SOURCE` | `source_id`、`source_name`、`product`、`vendor`、`log_type` 选一个 | 多值 `in` |
| IP/网段 | `WHITELIST_IP` | `direction=src/dst/either` + `values` | 多值 `cidr`；裸 IP 归一化为 `/32` 或 `/128` |
| 主机/资产 | `WHITELIST_HOST` | `host_name` 或 `asset_id` | 多值 `in` |
| 账号 | `WHITELIST_ACCOUNT` | 固定 `user_name` | 多值 `in` |
| 检测规则 | `WHITELIST_RULE` | `rule_id`、`rule_name`、`event_id`、`category` 选一个 | `rule_name` 支持 `contains`，其余 `in` |
| 事件内容 | `WHITELIST_EVENT` | `message` + `operator` | `contains`、`prefix`、`suffix`、`regex`，多值 OR |
| 事件指纹 | `WHITELIST_FINGERPRINT` | `values` + 可选 `source_id` | 多值 `fingerprint in` |
| 事件UID | `WHITELIST_EVENT_UID` | `values` + 可选 `source_id` | 多值 `event_uid in` |
| 组合自定义 | `WHITELIST_CUSTOM` | `conditions` | 直接使用现有 AND/OR DSL |

文本类型支持 `ignore_case`，默认区分大小写。每类规则至少 1 个、最多 100 个匹配值；正则最长 256 字符并沿用安全校验。结构化类型不提供 `severity`、`outcome`、资产重要性等附加限定，复杂组合统一使用 `WHITELIST_CUSTOM`。

结构化配置示例：

```json
{
  "stage": "STATIC",
  "rule_type": "WHITELIST_IP",
  "name": "内网来源",
  "priority": 10,
  "rule_config": {
    "direction": "src",
    "values": ["10.0.0.0/8", "192.168.1.10"]
  },
  "enabled": true
}
```

事件内容示例：

```json
{
  "stage": "STATIC",
  "rule_type": "WHITELIST_EVENT",
  "name": "健康检查",
  "priority": 100,
  "rule_config": {
    "operator": "contains",
    "values": ["health check", "readiness probe"],
    "ignore_case": true
  },
  "enabled": true
}
```

事件指纹示例：

```json
{
  "stage": "STATIC",
  "rule_type": "WHITELIST_FINGERPRINT",
  "name": "已确认误报指纹",
  "priority": 0,
  "permanent": false,
  "ttl_seconds": 604800,
  "rule_config": {
    "values": ["abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789"],
    "source_id": "waf-01",
    "ignore_case": false
  },
  "enabled": true
}
```

组合自定义示例：

```json
{
  "stage": "STATIC",
  "rule_type": "WHITELIST_CUSTOM",
  "name": "低危成功事件",
  "priority": 100,
  "conditions": "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"severity\",\"op\":\"in\",\"value\":[\"LOW\",\"INFO\"]},{\"field\":\"outcome\",\"op\":\"equal\",\"value\":\"success\",\"ignore_case\":true}]}"
}
```

服务端会把结构化 `rule_config` 编译为 `conditions` 后再校验和保存；`WHITELIST_CUSTOM` 以请求中的 `conditions` 为准。规则类型固定为 9 类白名单。

静态规则生命周期：

- 新建默认永久；关闭永久后使用 `ttl_seconds`，默认 604800 秒，范围 60–31536000 秒。
- 生命周期状态派生为 `ACTIVE`、`DISABLED`、`EXPIRED`、`REVOKED`。
- `EXPIRED` 仅停止匹配，规则仍保留并可编辑 TTL 续期。
- `REVOKED` 为不可恢复终态，记录保留可审计，不能重新启用、编辑或重排；软删除仍可用于清理。
- 更新时省略 `permanent` 和 `ttl_seconds` 会保留原过期时间；页面编辑默认不提交生命周期字段，只有打开“调整有效期”才选择永久或按 TTL 从现在重新计算。
- 事件详情“标记已处理”会调用 `POST /rules/mark-processed`，按范围创建事件指纹和/或事件UID规则，默认 7 天。

### 4.2 静态结果

- 白名单和上游已处理命中只写 `decision=SUPPRESSED` 决策，保留原始事件与命中审计，不进入动态阶段。
- 命中审计只展示 `WHITELIST` 和 `UPSTREAM_HANDLED` 两类来源。
- 未命中事件写 `decision=KEPT`，并在同一批次内存中直接执行动态规则。
- 手动重放把原本保留的事件改为抑制时，只覆盖该事件的决策；结果失去全部成员时，运行结束聚合写入 0 成员墓碑。

## 5. 动态规则

### 5.1 `EXACT_DUPLICATE`

按事件指纹在固定窗口内去重。指纹排除 `event_uid` 和 `received_at`，包含规范化标准字段、`event_time`、`message`、`raw_payload`、`labels`、`ext`。

```json
{
  "stage": "DYNAMIC",
  "rule_type": "EXACT_DUPLICATE",
  "name": "低危重复日志",
  "priority": 100,
  "window_seconds": 300,
  "conditions": "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"severity\",\"op\":\"in\",\"value\":[\"LOW\",\"INFO\"]}]}"
}
```

### 5.2 `TIME_WINDOW_GROUP`

按 1–8 个白名单字段分组并合并。窗口按 `event_time` 对齐到固定边界，默认 300 秒，可配置 30–86400 秒。

```json
{
  "stage": "DYNAMIC",
  "rule_type": "TIME_WINDOW_GROUP",
  "name": "同目标端口扫描合并",
  "priority": 20,
  "window_seconds": 300,
  "group_by": "src_ip,dst_ip,dst_port",
  "conditions": "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"category\",\"op\":\"equal\",\"value\":\"intrusion\"}]}"
}
```

### 5.3 窗口、迟到与 ID

```text
window_start = floor(event_time, window_seconds)
cluster_id   = sha256(mode | rule_id | window_start | group_key)
event_result = sha256("EVENT" | event_uid)
cluster_result = cluster_id
```

迟到容差默认 120 秒。超过容差的事件仍会处理并标记 `late_event=true`，结果可继续追加。

同一事件只命中优先级最高的一个动态规则；未命中规则的保留事件生成单事件结果。

动态阶段只读取当前批次中静态保留的事件，静态抑制事件不进入合并与评分；不回读中间交接表。动态规则本身不产生 `SUPPRESSED`，合并成员和规则命中在结果详情查看。

## 6. 规则编译、验证与试算

- `POST /rules/compile`：接收 `rule_type` 与 `rule_config`（也兼容 `match_field`、`values`、`direction`、`operator`、`match_mode`、`ignore_case` 扁平字段），返回编译后的 `conditions`、规范化 `rule_config` 和匹配摘要。
- `POST /rules/validate`：只校验条件 JSON。
- `POST /rules/test`：使用一条示例事件试算条件是否命中。

页面先调用 `/rules/compile` 预览条件，再调用 `/rules/test` 试算。这些接口都是只读，不写入规则或决策。
