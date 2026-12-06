# 标准事件契约

## 1. 接入链路

```text
厂商日志 → 外部适配器 → Kafka denoise-event-raw
        → 02_push-task VRL 校验/规范化 → ClickHouse denoise_raw_event
        → 非法记录进入 denoise-event-dead-letter
```

外部适配器负责把 Syslog、CEF、LEEF 或厂商 JSON 转换为本契约。插件不直接消费厂商原始报文。

环境变量：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `DENOISE_EVENT_TOPIC` | `denoise-event-raw` | 标准事件 Topic |
| `DENOISE_DLQ_TOPIC` | `denoise-event-dead-letter` | 校验失败死信 Topic |
| `DENOISE_EVENT_GROUP_ID` | `denoise-raw-clickhouse-v1` | Kafka 消费组 |
| `DENOISE_BTW_RAW_TOPIC_0001`–`0004` | `denoise-btw-raw-0001`–`denoise-btw-raw-0004` | denoise 自产的 BTW 原始 Topic |
| `DENOISE_BTW_STANDARDIZE_GROUP_0001`–`0004` | `zenvis-denoise-btw-standardize-0001`–`0004` | BTW 标准事件转换消费组 |
| `DENOISE_BTW_TABLE_GROUP_0001`–`0004` | `zenvis-denoise-btw-clickhouse-0001`–`0004` | BTW 原始表入库消费组 |
| `DENOISE_BTW_RAW_DLQ_TOPIC` | `denoise-btw-raw-dead-letter` | BTW 原始表转换失败死信 Topic |
| `DENOISE_FILE_DLQ_TOPIC` | `denoise-file-dead-letter` | BTW 标准事件转换失败死信 Topic |

## 2. 顶层字段

JSON 字段统一 `snake_case`，`schema_version` 首版固定 `1.0`。时间统一 UTC。

| 字段 | 必填 | 类型 | 说明 |
| --- | --- | --- | --- |
| `schema_version` | 否 | string | 固定 `1.0`，缺省按 `1.0` 处理 |
| `event_uid` | 是 | string | 8–128 位稳定事件标识 |
| `source_id` | 是 | string | 数据源稳定标识，最长 128 |
| `source_name` | 否 | string | 数据源名称 |
| `product` | 否 | string | 产品名称 |
| `vendor` | 否 | string | 厂商名称 |
| `log_type` | 否 | string | `firewall`、`waf`、`edr`、`ids`、`auth` 等 |
| `event_id` | 否 | string | 厂商事件或检测规则事件编号 |
| `event_time` | 是 | RFC3339 | 事件实际发生时间 |
| `received_at` | 否 | RFC3339 | 由接入任务生成，上游值会被覆盖 |
| `severity` | 否 | enum | 见枚举 |
| `category` | 否 | string | 标准化分类，例如 `malware`、`intrusion` |
| `rule_id` | 否 | string | 上游检测规则编号 |
| `rule_name` | 否 | string | 上游检测规则名称 |
| `attack_stage` | 否 | enum | MITRE 风格固定枚举 |
| `src_ip` / `src_port` | 否 | string / int | 源地址与端口 |
| `dst_ip` / `dst_port` | 否 | string / int | 目的地址与端口 |
| `user_name` | 否 | string | 用户或服务身份 |
| `host_name` | 否 | string | 主机名 |
| `asset_id` | 否 | string | 标准化资产标识 |
| `asset_criticality` | 否 | enum | 资产重要性 |
| `action` | 否 | string | `allow`、`deny`、`block`、`alert`、`login`、`execute` 等 |
| `outcome` | 否 | string | `success`、`failure`、`blocked`、`unknown` 等 |
| `handling_status` | 否 | enum | 上游处置状态 |
| `confidence` | 否 | number | 0–1；缺失按 0.5 参与评分 |
| `message` | 否 | string | 标准化事件描述 |
| `raw_payload` | 否 | string | 脱敏后的厂商原始载荷；为空时使用原始 JSON |
| `labels` | 否 | object/array/string | 规范化为 JSON 字符串保存 |
| `ext` | 否 | object/array/string | 规范化为 JSON 字符串保存 |

## 3. 枚举

`severity`：

```text
CRITICAL / HIGH / MEDIUM / LOW / INFO / UNKNOWN
```

`handling_status`：

```text
OPEN / HANDLED / CLOSED / FALSE_POSITIVE / IGNORED / UNKNOWN
```

`asset_criticality`：

```text
CRITICAL / HIGH / MEDIUM / LOW / UNKNOWN
```

`attack_stage`：

```text
RECON / INITIAL_ACCESS / EXECUTION / PERSISTENCE / PRIVILEGE_ESCALATION
/ DEFENSE_EVASION / CREDENTIAL_ACCESS / DISCOVERY / LATERAL_MOVEMENT
/ COLLECTION / COMMAND_AND_CONTROL / EXFILTRATION / IMPACT / UNKNOWN
```

未知枚举值不会进入死信，而是统一规范化为 `UNKNOWN`。

## 4. 校验与死信

以下情况进入 `denoise-event-dead-letter`：

- 消息不是合法 JSON，或根节点不是对象。
- 缺少 `event_uid`、`source_id` 或 `event_time`。
- `event_uid` 长度不在 8–128。
- `event_time` 不是 RFC3339，或比当前时间超前超过 10 分钟。
- `src_ip` / `dst_ip` 不是合法 IPv4 或 IPv6 字面量。
- `src_port` / `dst_port` 不是 0–65535 的整数。
- `confidence` 不在 0–1。
- 单条标准事件超过 1 MiB。
- `schema_version` 不是 `1.0`。

死信记录保留原消息、错误原因和接入元数据，便于适配器修复后重放。

## 5. 事件标识与幂等

`event_uid` 是原始表的 Replacing 排序键。相同 `event_uid` 重复写入时，只保留最新副本。

推荐生成方式：

```text
sha256(source_id | event_id | event_time | raw_payload)
```

`received_at` 由接入任务生成，不参与事件指纹。动态精确去重指纹排除 `event_uid` 和 `received_at`，包含规范化后的标准字段、`event_time`、`message`、`raw_payload`、`labels` 与 `ext`。

## 6. 示例

```json
{
  "schema_version": "1.0",
  "event_uid": "3f7d9c1a5b2e4f60a8c1d2e3f4051627",
  "source_id": "waf-01",
  "source_name": "边界 WAF",
  "product": "WAF",
  "vendor": "Example",
  "log_type": "waf",
  "event_id": "rule-1001",
  "event_time": "2026-11-25T10:00:00.000Z",
  "severity": "HIGH",
  "category": "intrusion",
  "rule_id": "1001",
  "rule_name": "SQL 注入",
  "attack_stage": "INITIAL_ACCESS",
  "src_ip": "203.0.113.10",
  "src_port": 45123,
  "dst_ip": "10.24.8.15",
  "dst_port": 443,
  "user_name": "alice",
  "host_name": "web-01",
  "asset_id": "asset-001",
  "asset_criticality": "HIGH",
  "action": "block",
  "outcome": "blocked",
  "handling_status": "OPEN",
  "confidence": 0.92,
  "message": "检测到 SQL 注入",
  "raw_payload": "{\"client\":\"203.0.113.10\",\"uri\":\"/login\"}",
  "labels": {"env": "prod"},
  "ext": {"request_id": "req-1"}
}
```

`labels` 与 `ext` 在 ClickHouse 中保存为规范化 JSON 字符串；首版不参与规则条件匹配。

## 7. 内置 BTW 原始日志适配

插件新增 BTW `0001–0004` 文件转发任务，直接读取 `/data/jmr/0001`–`/data/jmr/0004`，按行原样写入 `denoise-btw-raw-0001`–`denoise-btw-raw-0004`。这组 Topic 只由 denoise 生产和消费，不依赖 btw 插件的原始 Topic。完整链路如下：

| 链路 | 配置文件 | 输出 | 失败死信 |
| --- | --- | --- | --- |
| 文件转发 | `02_push-task/denoise-btw-file-to-kafka.yaml` | `denoise-btw-raw-0001`–`0004` | 无；读取或发送失败由 Vector 重试并输出日志 |
| 标准事件转换 | `02_push-task/denoise-btw-file-ingest.yaml` | `denoise-event-raw` | `denoise-file-dead-letter` |
| 原始表入库 | `02_push-task/denoise-btw-raw-kafka-to-clickhouse.yaml` | `denoise_btw_0001`–`denoise_btw_0004` | `denoise-btw-raw-dead-letter` |
| 1002 样本归档 | `02_push-task/denoise-btw-1002-to-minio.yaml` | `denoise-attachments/denoise/1002/` | 保留原文件并输出错误日志 |

文件转发任务监听四类目录下的 `*.csv` 与 `*.txt`，首次启动读取全部历史文件，后续由 Vector checkpoint 续读。两条 Kafka 消费链路共用同一组原始 Topic，但使用独立消费组，可分别启停和回放。

标准事件转换链路把 `|++|` 分隔的定长文本转换为本契约后写入 `denoise-event-raw`，因此仍经过第 4 节的统一校验、`denoise-event-dead-letter` 和 `denoise_raw_event` 入库链路。

| 类型 | 原始 Topic | 字段数 | 时间字段 | 输出 `log_type` |
| --- | --- | --- | --- | --- |
| `0001` 受控事件 | `denoise-btw-raw-0001` | 74 | `foundTime`（`f[10]`） | `btw-0001` |
| `0002` 威胁事件 | `denoise-btw-raw-0002` | 74 | `foundTime`（`f[11]`） | `btw-0002` |
| `0003` 传播事件 | `denoise-btw-raw-0003` | 79 | `foundTime`（`f[15]`） | `btw-0003` |
| `0004` 专题任务 | `denoise-btw-raw-0004` | 54 | `eventTime`（`f[17]`） | `btw-0004` |

`0002` 数据字典总览中的 106 个字段包含 3 种 `eventExtendInfo` 扩展 JSON 的变体；原始行本身为 74 个 `|++|` 分隔字段，扩展属性以 JSON 保存在 `event_extend_info` 列中，不平铺入库。

Topic 可通过 `DENOISE_BTW_RAW_TOPIC_0001` 至 `DENOISE_BTW_RAW_TOPIC_0004` 覆盖，生产者与两个消费者共用同一组默认值。标准事件转换使用 `DENOISE_BTW_STANDARDIZE_GROUP_0001`–`0004`，原始表入库使用 `DENOISE_BTW_TABLE_GROUP_0001`–`0004`，互不影响。

标准事件转换链路中，适配器级失败（字段数不符、时间非法、单行超过 1 MiB）写入 `denoise-file-dead-letter`（`DENOISE_FILE_DLQ_TOPIC`），不会进入标准事件 Topic。原始表入库链路的转换失败写入 `denoise-btw-raw-dead-letter`（`DENOISE_BTW_RAW_DLQ_TOPIC`）。

`denoise-event-ingest.yaml` 不区分事件来自外部标准适配器还是 BTW 原始 Topic 转换链路，继续执行同一套 JSON、时间、枚举、IP、端口和大小校验。

转换规则：

- `event_uid = sha256(source_id|event_id|event_time_utc|原始行)`；`source_id = btw-000N-{device_id}`。`device_id` 为空时用 `unknown`，超过 100 字符时截断，保证 `source_id` 不超过 128 字符。
- BTW 时间按 `Asia/Shanghai` 解析，输出 UTC RFC3339。
- `0002` 的 `eventExtendInfo`、`0004` 的 `detail_info` 先 Base64 解码再解析 JSON，兼容明文 JSON；均失败时保留 `{"_raw": 原值}`，事件继续入库。
- `severity` 1/2/3 映射为 `HIGH/MEDIUM/LOW`；`0003` 没有危害等级和可信度字段，分别固定为 `UNKNOWN` 与 `null`。
- `reliability` 3/2/1 映射为 `0.9/0.6/0.3`；`0003` 没有可信度字段。
- `attackStatus` 1/2/3/4 映射为 `success/failure/attempt/unknown`；`0004` 没有攻击状态字段，固定为 `unknown`。
- `0001`、`0002`、`0004` 使用各自的 `killChain` 字段映射攻击阶段；`0003` 没有该字段，固定为 `UNKNOWN`。
- `host_name` 分别取 `0001` 的首个 `m_id`、`0002` 的 `srcInfo`、`0004` 的 `sampleName`；`0003` 留空。
- 非法 IP 置空并在 `ext.btw.invalid_src_ip/invalid_dst_ip` 保留原值；端口非整数或越界归 0。
- `labels` 固定包含 `{"ingest":"btw-raw","log_type":"000N","event_type":"6位分类码","device_id":"..."}`；其余厂商字段放入 `ext.btw`，`payload` 数组只写入原始表，标准事件仅通过 `raw_payload` 保留整行。
