# 数据模型与 DDL

## 1. ClickHouse 实体

插件使用 `9501–9507`：`9501–9503` 为降噪业务表，`9504–9507` 为 BTW 原始日志元数据表。降噪表 Attribute 使用 `9501xx`、`9502xx`、`9503xx`，BTW 表使用 `9504xx`、`9505xx`、`9506xx`、`9507xx`。所有实体分别由平台按 `01_meta/meta-denoise.json` 与 `01_meta/meta-denoise-btw-raw.json` 自动建表；`zenvis_id`、`zenvis_insert_time`、`zenvis_update_time` 由平台注入，不在 Meta 中重复声明。

| Entity ID | 实体 | 表 | 引擎 | 排序键 | 分区 | TTL |
| --- | --- | --- | --- | --- | --- | --- |
| 9501 | `denoise_raw_event` | `denoise_raw_event` | `ReplacingMergeTree(received_at)` | `event_uid` | `toYYYYMM(received_at)` | 90 天 |
| 9502 | `denoise_event_decision` | `denoise_event_decision` | `ReplacingMergeTree(updated_at)` | `event_uid` | 不分区 | 90 天 |
| 9503 | `denoise_result` | `denoise_result` | `ReplacingMergeTree(updated_at)` | `result_id` | 不分区 | 180 天 |
| 9504 | `denoise_btw_0001_controlled_event` | 同名 | `MergeTree()` | `event_id, found_time` | `toYYYYMM(zenvis_insert_time)` | 无 |
| 9505 | `denoise_btw_0002_security_threat_event` | 同名 | `MergeTree()` | `event_id, found_time` | `toYYYYMM(zenvis_insert_time)` | 无 |
| 9506 | `denoise_btw_0003_propagation_event` | 同名 | `MergeTree()` | `event_id, found_time` | `toYYYYMM(zenvis_insert_time)` | 无 |
| 9507 | `denoise_btw_0004_topic_event` | 同名 | `MergeTree()` | `event_id, event_time` | `toYYYYMM(zenvis_insert_time)` | 无 |

决策表和结果表都不使用 `updated_at` 月分区。`updated_at` 会随重放、迟到事件和簇聚合持续变化，若按它分区，同一 `event_uid`/`result_id` 会落在不同分区，`FINAL` 无法跨分区收敛，导致成员数重复和结果重复展示。TTL 由 `updated_at` 控制；原始表按稳定的 `received_at` 月分区。

降噪链路不使用中间交接表。静态抑制事件只写 `denoise_event_decision`；保留事件在同一批次内存中直接执行动态规则，运行结束再按受影响的 `result_id` 统一读取 `denoise_event_decision FINAL` 聚合结果。

BTW 四张表沿用《僵木蠕数据定义》v3.0 的字段和表语义：`MergeTree()`、按 `zenvis_insert_time` 月分区、无 TTL，业务时间列 `found_time`/`event_time` 使用 `DateTime`。字段数量分别为 74/74/79/54，Attribute ID 分别使用 `950401–950474`、`950501–950574`、`950601–950679`、`950701–950754`。

`0001`、`0002`、`0003`、`0004` 的 `payload` 保存为 `Array(String)`；`m_id` 保存为 `Array(String)`。`0002` 的 `event_extend_info` 和 `0004` 的 `detail_info` 保存为 `json`，不平铺扩展属性。`0002`、`0003` 中可空的 `start_time`、`end_time`、`malware_catch_time` 使用 `Nullable(DateTime)`。

这四张表由 `denoise-btw-raw-kafka-to-clickhouse.yaml` 写入，不参与 denoise 降噪、评分与结果合并。

元数据保留以下跳转：

- `event_id` 打开 denoise 详情页 `/#/service/low-code-page/com.coolxer.plugin.denoise.detail?entity=denoise_btw_000N_*&record_id={zenvis_id}`。
- `src_ip`、`dst_ip`、`dest_ip` 打开 denoise IP 统计页 `/#/service/low-code-page/com.coolxer.plugin.denoise.ip-statistics?ip={字段}`。
- `0003` 的 `malware_name` 下载 denoise 归档的样本：`/zenvis/api/v1/minio/download?objectName=denoise/1002/{malware_md5}.tar.gz&bucket=denoise-attachments`。`denoise-btw-1002-to-minio.yaml` 将 `/data/jmr/1002` 下的样本包上传到该前缀，成功后移入原目录的 `.uploaded/`。

详情页与 IP 统计页直接由上述链接打开，不复制四个列表页，也不新增应用菜单入口。

### 1.0 时间约定

- 外部标准事件和 API 请求/响应统一使用 UTC RFC3339；`event_json` 由后端按字段实时重建，时间统一输出 UTC RFC3339。
- ClickHouse 的降噪业务时间列使用 `DateTime64(3, 'Asia/Shanghai')`，写入和读取都按 Asia/Shanghai 墙上时间；`zenvis_insert_time` 由平台按 Asia/Shanghai 注入。
- MySQL 运行和审计时间使用 UTC 墙上时间；`started_at`、`finished_at`、`create_time` 使用 `UTC_TIMESTAMP(3)`。
- Java 只在 ClickHouse 边界使用 `TimeSupport.clickhouseTime` / `TimeSupport.rfc3339FromClickhouse`；MySQL 和 API 边界使用 `TimeSupport.mysqlUtc` / `TimeSupport.rfc3339FromMysql`。
- 低代码页面接收 API 的 UTC 时间后，以 `Asia/Shanghai` 展示。

### 1.1 `denoise_raw_event`

保存标准字段和原始载荷，是重放的事实来源。

关键列：

- 身份：`event_uid`、`schema_version`、`source_id`、`source_name`、`event_id`
- 来源：`product`、`vendor`、`log_type`
- 时间：`event_time`、`received_at`
- 分类：`severity`、`category`、`rule_id`、`rule_name`、`attack_stage`
- 网络与主体：`src_ip`、`src_port`、`dst_ip`、`dst_port`、`user_name`、`host_name`、`asset_id`、`asset_criticality`
- 处置：`action`、`outcome`、`handling_status`、`confidence`
- 内容：`message`、`raw_payload`、`labels`、`ext`

`labels`、`ext` 为 JSON 字符串。首版规则条件不匹配 `labels`/`ext`。详情页和 API 的 `event_json` 不落库，由后端把标准字段、`raw_payload`、`labels`、`ext` 组装后序列化；该结果不保证与接入时 JSON 字节级一致，厂商原始内容以 `raw_payload` 为准。

### 1.2 `denoise_event_decision`

逐事件保存静态与动态决策，也是幂等重跑和结果聚合的依据。

关键列：

- `event_uid`、`run_id`、`source_id`、`event_time`、`received_at`
- `handling_status`、`fingerprint`
- `static_decision`、`static_rule_id`
- `dynamic_rule_id`、`cluster_id`、`result_id`
- `decision`：`KEPT` 或 `SUPPRESSED`
- `suppress_reason`、`late_event`
- 聚合快照：`asset_id`、`user_name`、`src_ip`、`dst_ip`、`severity`、`attack_stage`、`asset_criticality`、`confidence`
- `updated_at`

### 1.3 `denoise_result`

按单事件或动态簇聚合的降噪结果。

关键列：

- `result_id`、`result_type`、`cluster_id`、`dynamic_rule_id`
- `representative_event_uid`
- 代表事件字段：来源、产品、规则、分类、严重度、攻击阶段、IP、用户、主机、资产
- `first_event_time`、`last_event_time`、`member_count`
- `risk_score`、`priority`、`score_breakdown`、`priority_reason`
- `late_event`
- `detail_json`：最多 1000 个成员 ID、每类最多 200 个去重样本、精确去重计数
- `created_at`、`updated_at`

## 2. 保留与重放墓碑

- 原始事件 90 天；决策明细 90 天；结果 180 天。
- 手动重放可能使旧结果失去全部成员。此时写入 `member_count=0` 的墓碑结果，查询统一过滤 `member_count > 0`，避免展示失效结果。
- 结果与决策查询使用 `FINAL`，避免 ReplacingMergeTree 中间态重复。
- 超过 90 天的决策无法精确重算；结果仍可在 180 天内只读查看。

## 3. MySQL 表

迁移目录：`03_api/migrations/mysql`。首版只有
`V001__init_denoise_1_0_0.sql`，创建 `t_denoise_rule`、`t_denoise_score_profile`、
`t_denoise_run`、`t_denoise_schedule`、`t_denoise_worker_lease`、`t_denoise_audit`
六张表，并写入默认评分 Profile、三条动态规则和四条静态白名单：内网低危成功事件、
本地回环低危事件、BTW 0001 规则 `CS038501010500000000000100033068` 误报、
考核测试靶机 `211.139.3.172` / `117.187.9.94`（源或目的 IP）。

### 3.1 `t_denoise_rule`

| 列 | 说明 |
| --- | --- |
| `stage` | `STATIC` 或 `DYNAMIC` |
| `rule_type` | 9 类静态白名单、`EXACT_DUPLICATE` 或 `TIME_WINDOW_GROUP` |
| `conditions` | 编译后的 AND/OR 条件 JSON |
| `rule_config` | 结构化白名单配置 JSON；`WHITELIST_CUSTOM` 以 `conditions` 为准 |
| `priority` | 越小越先评估 |
| `window_seconds` | 动态窗口 30–86400 秒 |
| `group_by` | 动态合并的 1–8 个白名单字段 |
| `enabled` | 是否启用 |
| `permanent` | 静态规则是否永久有效，默认 `1` |
| `expires_at` | 静态规则 TTL 过期时间；永久规则为空 |
| `revoked_by`、`revoked_at` | 静态规则撤销审计；撤销后不参与匹配 |
| `action` | 由类型派生：静态白名单为抑制，动态规则为合并 |
| `deleted` | 软删除 |
| 审计列 | `created_by`、`updated_by`、`create_time`、`update_time` |

静态规则参与匹配的条件为 `deleted=0`、`enabled=1`、`revoked_at IS NULL`，且
`permanent=1` 或 `expires_at > UTC_TIMESTAMP(3)`。静态规则统一按 `priority ASC, id ASC`
评估。更新请求省略 `permanent` 和 `ttl_seconds` 时保留原过期时间；显式设置
`permanent=false` 或仅提供 `ttl_seconds` 时从当前时间重新计算。撤销只停止匹配并保留记录，
不会物理删除规则。

### 3.2 `t_denoise_score_profile`

保存权重、映射、阈值与 ACTIVE 状态。数据库层不强制单一 ACTIVE，服务层激活时会将其他 Profile 置为 INACTIVE。

### 3.3 定时任务与运行

- `t_denoise_schedule`：单行 `id=1` 全局任务配置，保存启用状态、5 段 Cron、开始/结束天与小时偏移、更新人和更新时间。默认启用 `10 0 * * *`、开始偏移 1 天、结束偏移 0 天。
- `t_denoise_run`：模式（`AUTO` 定时、`MANUAL` 手动）、计划时点 `scheduled_for`、状态、时间范围、扫描/抑制/保留/合并统计、错误、操作人。`scheduled_for` 唯一且允许为空，用于定时时点幂等；不保存运行水位。
- `t_denoise_worker_lease`：单 runner lease、owner、过期时间、心跳。
- `t_denoise_audit`：规则创建/更新/撤销、评分、定时配置和运行等写操作的前后值与操作人。

定时任务使用 `Asia/Shanghai` 时区。计划窗口按计划执行时刻计算，区间为左闭右开；默认每天 `00:10` 执行，范围为前一日 `00:10` 到当日 `00:10`。首次启用或恢复时只补跑最近一个到期时点，失败不自动重试。

运行记录与审计默认保留 180 天，由 Worker 每日维护任务清理。

## 4. 查询约束

- 所有自定义查询使用固定表名、参数绑定和白名单排序字段。
- 分页最大 200。
- 原始事件未传时间范围时默认最近 7 天，最长 7 天。
- 结果接口未传时间范围时默认最近 7 天，最长 31 天；静态命中审计、运行、统计接口默认最近 24 小时，最长 31 天；总览页默认最近 7 天。概览统计统一按 `event_time` 计算，并额外返回 `received_events` 展示范围内入库量。
- 关键字只搜索 `event_uid`、`event_id`、`rule_id`、`src_ip`、`dst_ip`、`user_name`、`host_name`；消息全文搜索限制在 7 天内。
- 没有任意 SQL、脚本、表达式执行或外部 URL 正则。
