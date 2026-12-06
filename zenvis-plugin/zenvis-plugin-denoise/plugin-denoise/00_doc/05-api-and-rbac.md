# REST API 与权限

## 1. 基础约定

统一前缀：

```text
/api/v1/plugin/com.coolxer.plugin.denoise
```

响应：

```json
{
  "status": 0,
  "msg": "请求成功",
  "data": {}
}
```

成功 `status=0`。HTTP 错误同时返回对应状态码与 `ResponseWrap`。

分页参数使用 `page`、`perPage`，最大 `perPage=200`。分页数据：

```json
{
  "items": [],
  "total": 0,
  "page": 1,
  "per_page": 20
}
```

## 2. 接口清单

### BTW 载荷解码

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/payload/base64/decode` | 只读解码 BTW 详情页提交的 Base64 载荷，不执行载荷内容 |

请求：

```json
{"payloads": ["SGVsbG8=", "data:text/plain;base64,SGVsbG8="]}
```

该接口与 btw 保持相同契约，成功响应直接返回 `DecodeResponse`（不使用 `ResponseWrap`）：

```json
{
  "requestedCount": 1,
  "processedCount": 2,
  "decodedCount": 2,
  "failedCount": 0,
  "truncated": false,
  "segments": [
    {
      "index": 0,
      "status": "decoded",
      "encoding": "standard",
      "byteLength": 5,
      "sha256": "…",
      "contentKind": "text",
      "mediaHint": "unknown",
      "textPreview": "Hello",
      "hexPrefix": null,
      "previewTruncated": false,
      "error": null
    }
  ]
}
```

支持标准 Base64、URL-safe、可选填充、Data URI 与逗号分隔的多个片段。空片段返回 `empty`，非法值返回 `invalid_base64`；解码结果只做文本/十六进制预览，不截断完整文本，也不执行载荷。

### 规则

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/rules` | 分页查询；参数 `stage`、`rule_type`、`enabled`、`status`、`keyword` |
| POST | `/rules` | 创建规则 |
| GET | `/rules/{id}` | 规则详情 |
| POST | `/rules/{id}/update` | 更新规则 |
| POST | `/rules/{id}/enable` | 启用 |
| POST | `/rules/{id}/disable` | 停用 |
| POST | `/rules/{id}/revoke` | 撤销静态规则；记录保留且不可恢复 |
| POST | `/rules/{id}/reorder` | 调整 priority，body `{"priority": 10}` |
| DELETE | `/rules/{id}` | 软删除 |
| POST | `/rules/mark-processed` | 按事件快捷创建事件指纹/事件UID白名单 |
| POST | `/rules/compile` | 只读编译结构化白名单，返回 `conditions`、规范化 `rule_config` 和匹配摘要 |
| POST | `/rules/validate` | 校验条件 JSON |
| POST | `/rules/test` | 示例事件试算 |

`GET /rules` 的 `rule_type` 支持 `WHITELIST_SOURCE`、`WHITELIST_IP`、`WHITELIST_HOST`、`WHITELIST_ACCOUNT`、`WHITELIST_RULE`、`WHITELIST_EVENT`、`WHITELIST_FINGERPRINT`、`WHITELIST_EVENT_UID`、`WHITELIST_CUSTOM`、`EXACT_DUPLICATE`、`TIME_WINDOW_GROUP`。结构化规则使用 `rule_config`，服务端编译后覆盖 `conditions`。

静态规则请求和响应增加：

- 请求：`permanent`、`ttl_seconds`；指纹/事件UID规则可使用 `source_id`。
- 响应：`permanent`、`expires_at`、`revoked_at`、`status`。
- `status` 为 `ACTIVE`、`DISABLED`、`EXPIRED` 或 `REVOKED`；可用同名查询参数过滤。
- 静态规则默认永久；设置 `permanent=false` 时 TTL 默认 604800 秒，范围 60–31536000 秒。
- 更新请求省略 `permanent` 与 `ttl_seconds` 时保留原有效期；显式 `permanent=true` 清除过期时间；显式 `permanent=false` 或仅提供 `ttl_seconds` 时从当前时间重新计算。页面编辑默认不提交这两个字段，打开“调整有效期”后才提交。
- 撤销后不能编辑、启用、停用或重排，但仍可分页查询；动态规则不支持撤销。

`POST /rules/mark-processed` 请求：

```json
{"event_uid":"evt-00000001","scope":"BOTH","ttl_seconds":604800,"permanent":false,"reason":"人工确认已处理"}
```

`scope` 为 `EVENT`、`FINGERPRINT` 或 `BOTH`。默认 `BOTH`、7 天；响应为实际创建的一条或两条静态规则。

### 评分 Profile

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/score-profiles` | 分页查询 |
| POST | `/score-profiles` | 创建 |
| GET | `/score-profiles/{id}` | 详情 |
| POST | `/score-profiles/{id}/update` | 更新 |
| POST | `/score-profiles/{id}/activate` | 激活，其他自动 INACTIVE |
| DELETE | `/score-profiles/{id}` | 删除；ACTIVE 不可删除 |

不提供 `/processed-markers` 与 `/events/{event_uid}/mark-processed` 接口。
“标记已处理”直接创建 `WHITELIST_FINGERPRINT` 或 `WHITELIST_EVENT_UID` 规则，
决策响应不包含 `processed_marker_id`。

### 运行

所有响应中的时间字段均为 UTC RFC3339（以 `Z` 结尾）；低代码页面按 `Asia/Shanghai` 展示。ClickHouse 内部按 Asia/Shanghai 墙上时间存储，不改变对外 API 契约。

`GET /stats/trend` 的 `bucket` 同样是 UTC RFC3339 整点；总览页在图表适配器里换算成 `MM-DD HH:00` 的上海小时标签，不修改接口返回值。

`GET /stats/overview`、`/stats/trend`、`/stats/priority-distribution`、`/stats/sources` 均支持 `from`、`to` 参数。总览页默认按最近 7 天查询，可切换最近 24 小时、最近 30 天或自定义范围，单次统计最长 31 天；自定义时间按 `Asia/Shanghai` 解释后转换为 RFC3339 提交。原始事件列表的 `event_uid` 默认截断展示，悬停查看完整值，复制按钮仍复制完整 UID。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/schedule` | 查询全局定时任务配置、下次执行、下次范围和建议手动范围 |
| PUT | `/schedule` | 更新启用状态、Cron 和开始/结束偏移 |
| GET | `/runs` | 分页查询；参数 `from`、`to`、`status`、`mode` |
| GET | `/runs/{run_id}` | 运行详情 |
| POST | `/runs` | 仅触发手动运行；运行中返回 409 |

`GET /schedule` 返回：

- `enabled`、`cron_expression`、`timezone`：启用状态、5 段 Cron 和固定时区 `Asia/Shanghai`。
- `start_offset_days`、`start_offset_hours`、`end_offset_days`、`end_offset_hours`：计划时刻的相对偏移。
- `next_run_at`、`next_range_from`、`next_range_to`：下一次执行时点和该时点对应的时间窗。
- `suggested_manual_from`、`suggested_manual_to`：最近一次已到期时点的时间窗，用于手动触发预填。
- `latest_scheduled_at`、`latest_run_id`、`latest_run_status`：最近一次定时时点及其运行记录。
- `update_time`：配置更新时间。

`PUT /schedule` 请求示例：

```json
{
  "enabled": true,
  "cron_expression": "10 0 * * *",
  "start_offset_days": 1,
  "start_offset_hours": 0,
  "end_offset_days": 0,
  "end_offset_hours": 0
}
```

Cron 必须是 5 段表达式（分 时 日 月 周），且存在下一次执行时间；天偏移不得为负，小时偏移为 `0–23`，开始偏移必须严格大于结束偏移。保存后从下一次定时检查开始生效。

`GET /runs/{run_id}` 返回运行详情，除列表字段外还包含：

- `duration_seconds`：运行结束时的持续秒数；`RUNNING` 时为 `null`。
- `range_from`、`range_to`：定时或手动运行的 `event_time` 范围，采用左闭右开。
- `scheduled_for`：定时任务的计划时点；手动运行为 `null`。
- `created_at`：运行记录创建时间。

降噪任务页的“详情”入口打开 `com.coolxer.plugin.denoise.detail-run` 低代码页，展示触发方式、计划时点、数据范围与扫描、抑制、保留、合并统计。“关联查询入口”分别打开原始事件、静态白名单和降噪结果页面，通过低代码应用 `page` 参数定位 AMIS 页面，而不是降噪总览。

原始事件详情响应保留 `event_json` 字段，但该字段由后端按标准字段、`raw_payload`、
`labels`、`ext` 实时重建，时间统一为 UTC RFC3339；不保证与接入时 JSON 字节级一致。
决策响应不包含 `processed_marker_id`、`force_escalate`，结果响应不包含
`force_escalate`，运行详情不包含水位字段。

手动触发请求：

```json
{
  "mode": "MANUAL",
  "from_time": "2026-11-24T00:00:00Z",
  "to_time": "2026-11-24T06:00:00Z"
}
```

`mode` 只接受 `MANUAL`；`from_time` 必须早于 `to_time`，`to_time` 不得晚于当前时间，不限制时间跨度和回溯天数。

### 查询与统计

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/events` | 原始事件分页；参数 `from`、`to`、`source_id`、`severity`、`handling_status`、`keyword` |
| GET | `/events/{event_uid}` | 事件详情、决策与关联结果 |
| GET | `/suppressions` | 静态命中审计；参数 `from`、`to`、`source_id`、`static_decision`、`static_rule_id`、`keyword` |
| GET | `/results` | 结果分页；参数 `from`、`to`、`priority`、`result_type`、`source_id`、`keyword` |
| GET | `/results/{result_id}` | 结果详情、成员事件、逐事件决策 |
| GET | `/results/{result_id}/events` | 结果成员事件 |
| GET | `/stats/overview` | 事件时间口径的总量、入库量、抑制、保留、合并、P0/P1、降噪率 |
| GET | `/stats/trend` | 小时趋势 |
| GET | `/stats/priority-distribution` | 优先级分布 |
| GET | `/stats/sources` | 数据源事件量 |

前端高风险视图直接复用 `/results?priority=P0,P1`。结果列表返回 `source_name`、`priority_reason` 和 `risk_score`，详情接口返回 `score_breakdown`、成员事件与逐事件决策；插件不提供独立的风险优先级队列页面。

结果详情页面在适配器中解析 `score_breakdown` 和 `detail_json`，接口字段与数据结构保持不变：

- 六维研判展示风险总分、优先级及原因、贡献最高的两个维度、六维雷达图和逐维进度条；雷达轴最大值取当前评分 Profile 的权重，评分缺失或结果已删除时显示明确空状态。
- 聚合明细展示成员、资产、用户、源IP、目的IP、影响广度六张计数卡，以及实体覆盖图和资产/用户/源IP/目的IP 样本标签；影响广度取四类实体去重数量的最大值，不是四类之和。
- 源IP、目的IP 样本标签可携带 `ip`、`startTime`、`endTime` 打开 IP 统计页，时间按 `Asia/Shanghai` 格式化；时间无法解析时只传 `ip`。
- 页面不展示原始 JSON，也不展示成员事件ID样本；成员事件与逐事件决策表格仍截断展示事件UID，悬停查看完整值并支持复制。

### 运维

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/health` | MySQL、ClickHouse、lease、最近运行 |
| GET | `/auth` | `can_write`、`auth_mode` |

## 3. 查询限制

- 原始事件：未传 `from`/`to` 时默认最近 7 天，最长 7 天；消息全文检索同样限制 7 天。
- 结果接口未传 `from`/`to` 时默认最近 7 天，最长 31 天；静态命中审计、运行、统计接口默认最近 24 小时，最长 31 天；总览页默认查询最近 7 天。概览中的原始事件、趋势和数据源分布均按 `event_time`，`received_events` 单独按 `received_at` 统计范围内入库量。
- 分页最大 200。
- 关键字最长 100 个字符。

## 4. 写权限

| 调用方 | 写权限 |
| --- | --- |
| API Bearer | 自动允许，用于自动化 |
| 已登录页面用户 | 允许；写权限跟随 ZenVis 登录态 |
| 无有效会话 | 拒绝；返回 403 |

插件不维护额外用户白名单。所有写操作记录操作人、来源、前后值和结果。`GET /auth` 返回：

```json
{"can_write": true, "auth_mode": "PAGE"}
```

前端根据 `can_write` 隐藏写操作。即使隐藏失效，后端仍会返回 403。

## 5. 示例

创建 IP/网段结构化白名单：

```bash
curl -sS -X POST \
  -H "Authorization: Bearer ${ZENVIS_API_TOKEN}" \
  -H "Content-Type: application/json" \
  'http://127.0.0.1:8080/zenvis/api/v1/plugin/com.coolxer.plugin.denoise/rules' \
  -d '{
    "stage": "STATIC",
    "rule_type": "WHITELIST_IP",
    "name": "内网来源",
    "priority": 100,
    "rule_config": {"direction": "src", "values": ["10.0.0.0/8", "192.168.1.10"]},
    "enabled": true
  }'
```

编译预览：

```bash
curl -sS -X POST \
  -H "Authorization: Bearer ${ZENVIS_API_TOKEN}" \
  -H "Content-Type: application/json" \
  'http://127.0.0.1:8080/zenvis/api/v1/plugin/com.coolxer.plugin.denoise/rules/compile' \
  -d '{"rule_type":"WHITELIST_EVENT","rule_config":{"operator":"contains","values":["health check"],"ignore_case":true}}'
```

标记事件已处理：

```bash
curl -sS -X POST \
  -H "Authorization: Bearer ${ZENVIS_API_TOKEN}" \
  -H "Content-Type: application/json" \
  'http://127.0.0.1:8080/zenvis/api/v1/plugin/com.coolxer.plugin.denoise/rules/mark-processed' \
  -d '{"event_uid":"evt-00000001","scope":"BOTH","ttl_seconds":604800,"reason":"已确认误报"}'
```

保存定时任务配置：

```bash
curl -sS -X PUT \
  -H "Authorization: Bearer ${ZENVIS_API_TOKEN}" \
  -H "Content-Type: application/json" \
  'http://127.0.0.1:8080/zenvis/api/v1/plugin/com.coolxer.plugin.denoise/schedule' \
  -d '{
    "enabled": true,
    "cron_expression": "10 0 * * *",
    "start_offset_days": 1,
    "start_offset_hours": 0,
    "end_offset_days": 0,
    "end_offset_hours": 0
  }'
```

手动触发 6 小时范围：

```bash
curl -sS -X POST \
  -H "Authorization: Bearer ${ZENVIS_API_TOKEN}" \
  -H "Content-Type: application/json" \
  'http://127.0.0.1:8080/zenvis/api/v1/plugin/com.coolxer.plugin.denoise/runs' \
  -d '{"mode":"MANUAL","from_time":"2026-11-24T00:00:00Z","to_time":"2026-11-24T06:00:00Z"}'
```

## 6. 错误码

| HTTP | 场景 |
| --- | --- |
| 400 | 参数、条件、时间范围、枚举或 JSON 非法 |
| 403 | 未登录或无有效会话 |
| 404 | 规则、结果、运行或事件不存在/超过保留期 |
| 409 | 已有运行中任务，或删除 ACTIVE 评分 Profile |
| 503 | MySQL/ClickHouse/运行依赖不可用 |
