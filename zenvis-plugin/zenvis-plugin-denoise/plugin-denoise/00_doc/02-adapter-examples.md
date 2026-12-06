# 适配器示例

适配器是插件之外的轻量转换层，职责只有三件事：

1. 把厂商字段映射为标准字段。
2. 生成稳定 `event_uid`。
3. 把标准 JSON 写入 `denoise-event-raw`。

适配器不负责降噪判断，也不应直接写 ClickHouse。

## 1. 通用映射建议

| 标准字段 | WAF / IPS | 防火墙 | EDR | 身份认证 |
| --- | --- | --- | --- | --- |
| `source_id` | 设备实例 ID | 防火墙实例 ID | EDR 租户/实例 | IdP 实例 |
| `event_id` | 告警/规则事件 ID | 会话/策略事件 ID | 检测事件 ID | 登录事件 ID |
| `rule_id` | 规则编号 | 策略编号 | 检测规则编号 | 认证策略编号 |
| `severity` | 厂商严重级别映射 | 策略动作映射 | 检测严重度 | 失败原因映射 |
| `attack_stage` | 规则 ATT&CK 阶段 | 通常 UNKNOWN | 检测阶段 | CREDENTIAL_ACCESS |
| `src_ip` | 客户端 IP | 源地址 | 终端地址 | 客户端 IP |
| `dst_ip` | 站点/后端 IP | 目的地址 | 服务端地址 | IdP 地址 |
| `user_name` | 会话用户 | 认证用户 | 终端用户 | 登录用户 |
| `asset_id` | 站点资产 | 目的资产 | 终端资产 | 应用资产 |
| `handling_status` | 工单/误报状态 | 处置状态 | 隔离/已处理 | 已处理/误报 |

`source_id` 必须稳定；不要使用随机 UUID 或每次启动变化的实例名。

## 2. Python 适配器骨架

以下示例只依赖标准库，`send()` 由实际 Kafka 客户端实现：

```python
import hashlib
import json
from datetime import datetime, timezone


def event_uid(source_id: str, event_id: str, event_time: str, raw_payload: str) -> str:
    material = "|".join([source_id, event_id, event_time, raw_payload])
    return hashlib.sha256(material.encode("utf-8")).hexdigest()


def adapt(vendor_event: dict) -> dict:
    source_id = str(vendor_event["device_id"])
    event_id = str(vendor_event["alert_id"])
    event_time = vendor_event["timestamp"]
    raw_payload = json.dumps(vendor_event, ensure_ascii=False, separators=(",", ":"))
    return {
        "schema_version": "1.0",
        "event_uid": event_uid(source_id, event_id, event_time, raw_payload),
        "source_id": source_id,
        "source_name": vendor_event.get("device_name", source_id),
        "product": vendor_event.get("product", ""),
        "vendor": vendor_event.get("vendor", ""),
        "log_type": "waf",
        "event_id": event_id,
        "event_time": event_time,
        "severity": str(vendor_event.get("severity", "UNKNOWN")).upper(),
        "category": vendor_event.get("category", "intrusion"),
        "rule_id": str(vendor_event.get("rule_id", "")),
        "rule_name": vendor_event.get("rule_name", ""),
        "attack_stage": str(vendor_event.get("attack_stage", "UNKNOWN")).upper(),
        "src_ip": vendor_event.get("client_ip", ""),
        "src_port": vendor_event.get("client_port"),
        "dst_ip": vendor_event.get("server_ip", ""),
        "dst_port": vendor_event.get("server_port"),
        "user_name": vendor_event.get("user", ""),
        "host_name": vendor_event.get("host", ""),
        "asset_id": vendor_event.get("asset_id", ""),
        "asset_criticality": str(vendor_event.get("asset_criticality", "UNKNOWN")).upper(),
        "action": vendor_event.get("action", ""),
        "outcome": vendor_event.get("outcome", ""),
        "handling_status": str(vendor_event.get("status", "UNKNOWN")).upper(),
        "confidence": vendor_event.get("confidence"),
        "message": vendor_event.get("message", ""),
        "raw_payload": raw_payload,
        "labels": {"adapter": "waf-v1"},
        "ext": {"vendor_alert_id": event_id},
    }


def emit(standard_event: dict) -> None:
    # send(json.dumps(standard_event).encode("utf-8"), topic="denoise-event-raw")
    raise NotImplementedError
```

要点：

- `event_time` 必须带时区，推荐 `2026-11-25T10:00:00.000Z`。
- `event_uid` 必须基于稳定业务字段，不能包含随机数。
- `raw_payload` 先脱敏，再写入。
- 未知枚举可以保留厂商原值，接入任务会规范化为 `UNKNOWN`。
- 单条事件不超过 1 MiB。

## 3. Vector 预映射示例

如果适配器使用 Vector，可在写入 Kafka 前做最小映射：

```vrl
. = {
  "schema_version": "1.0",
  "event_uid": hash("sha256", join!([.device_id, .alert_id, .timestamp, .raw], separator: "|")),
  "source_id": to_string!(.device_id),
  "source_name": to_string(.device_name) ?? "",
  "product": "WAF",
  "vendor": "Example",
  "log_type": "waf",
  "event_id": to_string!(.alert_id),
  "event_time": to_string!(.timestamp),
  "severity": upcase(to_string(.severity) ?? "UNKNOWN"),
  "category": to_string(.category) ?? "intrusion",
  "rule_id": to_string(.rule_id) ?? "",
  "rule_name": to_string(.rule_name) ?? "",
  "attack_stage": upcase(to_string(.attack_stage) ?? "UNKNOWN"),
  "src_ip": to_string(.client_ip) ?? "",
  "src_port": to_int(.client_port) ?? null,
  "dst_ip": to_string(.server_ip) ?? "",
  "dst_port": to_int(.server_port) ?? null,
  "user_name": to_string(.user) ?? "",
  "host_name": to_string(.host) ?? "",
  "asset_id": to_string(.asset_id) ?? "",
  "asset_criticality": upcase(to_string(.asset_criticality) ?? "UNKNOWN"),
  "action": to_string(.action) ?? "",
  "outcome": to_string(.outcome) ?? "",
  "handling_status": upcase(to_string(.status) ?? "UNKNOWN"),
  "confidence": to_float(.confidence) ?? null,
  "message": to_string(.message) ?? "",
  "raw_payload": encode_json(.),
  "labels": {"adapter": "waf-v1"},
  "ext": {}
}
```

具体 VRL 函数可用性以部署的 Vector 版本为准；插件侧的 `02_push-task` 会再次执行完整校验。

## 4. 典型场景

- **WAF**：`rule_id` 保留检测规则，`attack_stage` 映射规则 ATT&CK 阶段，`raw_payload` 保存脱敏请求摘要。
- **防火墙**：`log_type=firewall`，`action=allow/deny`，`outcome` 保留会话结果；大量重复 allow 日志适合动态精确去重。
- **EDR**：`asset_id`、`host_name`、`user_name` 是行为合并的关键维度；`attack_stage` 尽量映射。
- **身份认证**：`user_name`、`src_ip`、`outcome` 是主要维度；`CREDENTIAL_ACCESS` 可提高评分。
- **云审计**：`asset_id` 使用云资源 ID，`category` 使用 `data`、`identity` 等分类。

## 5. 重放与死信

适配器修复字段后，应重新发送原始消息。由于 `event_uid` 稳定，重复写入不会在原始表产生重复行。

死信消息包含原始消息与错误原因。排查顺序：

1. 检查 JSON 是否合法。
2. 检查必填字段与 `event_time` 时区。
3. 检查 IP、端口、置信度范围。
4. 检查消息大小。
5. 修复后重放，不要修改已消费的正常事件。

## 6. 内置 BTW 0001–0004 原始日志适配

BTW 原始日志是 `|++|` 分隔的定长文本，字段顺序以《数据字典——僵木蠕 v3.0.1》和 btw 的 `btw-kafka-to-clickhouse.yaml` 为准。denoise 直接读取 `/data/jmr/0001`–`/data/jmr/0004` 下的 CSV/TXT，按行原样写入 `denoise-btw-raw-0001`–`denoise-btw-raw-0004`：

- `02_push-task/denoise-btw-file-to-kafka.yaml` 是唯一文件入口，首次启动读取全部历史文件，后续按 Vector checkpoint 续读。
- `02_push-task/denoise-btw-file-ingest.yaml` 把原始文本转换为标准事件并写入 `denoise-event-raw`，再由 `denoise-event-ingest.yaml` 统一校验入库。
- `02_push-task/denoise-btw-raw-kafka-to-clickhouse.yaml` 按 btw 数据字典直接写入 `denoise_btw_0001`–`denoise_btw_0004` 四张元数据表。
- `02_push-task/denoise-btw-1002-to-minio.yaml` 独立监听 `/data/jmr/1002/**/*.tar.gz`，把稳定的样本包上传到 `denoise-attachments` 桶的 `denoise/1002/` 前缀；它与日志读取链路互不依赖。

两条链路使用独立消费组，可分别启停，不依赖 btw 插件是否安装。

| 标准字段 | `0001` 受控事件 | `0002` 威胁事件 | `0003` 传播事件 | `0004` 专题任务 |
| --- | --- | --- | --- | --- |
| `event_id` | `f[1]` | `f[1]` | `f[1]` | `f[1]` |
| `rule_id` | `f[2]` | `f[2]` | `f[2]` | `f[2]` |
| `device_id` → `source_id` | `f[3]` | `f[3]` | `f[3]` | `f[4]` |
| `event_time` | `f[10]` | `f[11]` | `f[15]` | `f[17]` |
| `src_ip` / `src_port` | `f[17]` / `f[18]` | `f[14]` / `f[16]` | `f[37]` / `f[38]` | `f[9]` / `f[11]` |
| `dst_ip` / `dst_port` | `f[19]` / `f[20]` | `f[15]` / `f[17]` | `f[39]` / `f[40]` | `f[10]` / `f[12]`（源字段 `destIp` / `destPort`） |
| `payload` | `f[29]` → `Array(String)` | `f[32]` → `Array(String)` | 无 | `f[22]` → `Array(String)` |
| `event_extend_info` | 无 | `f[50]` → JSON | 无 | 无 |
| `detail_info` | 无 | 无 | 无 | `f[39]` → JSON |
| `area_send_time` | `f[55]` | `f[58]` | `f[51]` | `f[40]` |
| `category` | `botnet_controlled` | `network_threat` | `malware_propagation` | `topic_event` |

补充映射：

- `0001`：`m_id` 首段写入 `host_name`，证书、资产、流量和处置字段写入 `ext.btw`。
- `0002`：`srcInfo` 写入 `host_name`；`event_extend_info` 兼容 Base64 JSON 和明文 JSON。
- `0003`：`virus_name` 用于事件标题；`sender`、`receiver`、`email_subject`、`email_content`、`malware_*` 写入 `ext.btw`。
- `0004`：`sample_name` 写入 `host_name`；`detail_info` 兼容 Base64 JSON 和明文 JSON。
- 所有类型：`raw_payload` 保存原始整行；`payload` 只在原始表展开为数组，标准事件不重复展开；`handling_status` 固定 `UNKNOWN`，`action` 固定 `alert`。

验证方式（与 vectum 生产版本一致）：

```bash
docker run --rm \
  -e VECTOR_DANGEROUSLY_ALLOW_ENV_VAR_INTERPOLATION=true \
  -v "$(pwd)/02_push-task:/cfg:ro" \
  timberio/vector:0.62.0-debian test /cfg/denoise-btw-file-ingest.yaml

docker run --rm \
  -e VECTOR_DANGEROUSLY_ALLOW_ENV_VAR_INTERPOLATION=true \
  -v "$(pwd)/02_push-task:/cfg:ro" \
  timberio/vector:0.62.0-debian test /cfg/denoise-btw-raw-kafka-to-clickhouse.yaml
```
