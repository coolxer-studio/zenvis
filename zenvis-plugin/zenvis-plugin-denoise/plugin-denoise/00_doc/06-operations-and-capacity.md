# 运行、容量与排障

## 1. 调度生命周期

Worker 由 `DenoiseWorker` 管理，不使用 `@Scheduled`：

- `InitializingBean.afterPropertiesSet()` 创建两个守护单线程调度器：`denoise-worker` 与 `denoise-lease-heartbeat`。
- 首次等待 `DENOISE_WORKER_INITIAL_DELAY_SECONDS`（默认 30 秒），之后每 `DENOISE_WORKER_INTERVAL_SECONDS`（默认 30 秒）检查一次最近到期的 Cron 时点。
- 定时配置保存在 `t_denoise_schedule` 单行记录，固定使用 `Asia/Shanghai` 和 5 段 Cron；默认启用、每天 `00:10` 执行。
- 计划窗口按计划执行时刻计算：开始时间 = 计划时刻 − 开始偏移，结束时间 = 计划时刻 − 结束偏移；默认开始偏移 1 天、结束偏移 0 天，即计划时刻向前 24 小时。
- 首次启用、重新启用或停机恢复后，只补跑最近一个到期时点；错过多个时点不逐个补跑。
- 到点时已有运行则等待，运行结束后再检查并补跑最新时点；多个积压时点合并为最近一次，不创建 `QUEUED` 记录。
- `DisposableBean.destroy()` 停止调度器、等待任务最多 10 秒，并释放当前实例持有的 lease。
- 单批最多 `DENOISE_WORKER_BATCH_SIZE`（默认 20000）个事件；按 `event_time` 严格区间过滤，并用 `received_at ∈ [from − lateDays, to + lateDays)` 做分区裁剪，用 `zenvis_insert_time, zenvis_id` 升序游标分批读取直至范围结束。
- 定时和手动运行都不限制批数或时间跨度；只受 ClickHouse 原始事件保留期约束。
- 单批采用内存流水线：批内按 `event_uid` 去重 → 计算指纹 → 静态白名单/上游处置判断 → 保留事件直接进入动态规则 → 一次性写入决策。静态抑制事件只写 `SUPPRESSED` 决策，不写交接表。
- Worker 每批先用窄列查询定位批次边界，再按 `event_uid` 回表读取本批事件；查询不做 `FINAL` 合并，回表限制 `max_threads`，避免宽行排序和并发读缓冲耗尽 ClickHouse 内存。
- 运行期间只累计受影响的 `result_id`；达到 `DENOISE_MAX_DIRTY_RESULTS` 或运行结束时，按 `denoise_event_decision FINAL` 分片聚合结果并清空集合。
- `merged_clusters`/`merged_events` 在运行结束时从 `denoise_result FINAL` 按本次运行 `updated_at` 范围统计，避免分片聚合重复计数。
- 同一实例用内存标记避免并发运行；多实例用 MySQL lease 互斥。

相关环境变量：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `DENOISE_WORKER_INITIAL_DELAY_SECONDS` | `30` | 首次 Cron 检查等待 |
| `DENOISE_WORKER_INTERVAL_SECONDS` | `30` | Cron 检查间隔，最小 5 秒 |
| `DENOISE_WORKER_BATCH_SIZE` | `20000` | 单批上限，最大 20000 |
| `DENOISE_WORKER_LEASE_SECONDS` | `120` | lease 有效期，最小 30 秒 |
| `DENOISE_WORKER_HEARTBEAT_SECONDS` | `30` | lease 心跳间隔 |
| `DENOISE_LATE_TOLERANCE_SECONDS` | `120` | 动态窗口迟到容差 |
| `DENOISE_RETENTION_DAYS` | `180` | MySQL 运行记录与审计保留天数 |
| `DENOISE_SCAN_LATE_DAYS` | `7` | `received_at` 分区粗过滤前后放宽天数，范围 0–90 |
| `DENOISE_MAX_DIRTY_RESULTS` | `200000` | 内存中待聚合 `result_id` 上限，范围 1–1000000 |

## 2. Lease 与异常恢复

1. 运行开始前执行 `tryAcquireLease`；成功条件为 lease 为空、属于当前实例或已过期。
2. 获取 lease 后启动心跳，把 `expires_at` 延长到当前时间 + lease 有效期。
3. 运行结束、失败或实例停止时，只有 owner 匹配才释放 lease。
4. 新实例获取 lease 后，把 `started_at` 早于 lease 期限的遗留 `RUNNING` 运行标记为 `INTERRUPTED`。
5. 手动运行在已有运行或 lease 被占用时返回 409；定时运行等待并在当前运行结束后补跑。
6. 心跳失败会使 lease 自然过期，避免故障实例长期占用。

## 3. 定时任务与失败语义

运行按固定顺序落盘：

```text
静态决策与动态决策（同一批内存处理） → 运行结束/上限触发受影响结果聚合 → 结果表
```

- `t_denoise_run.scheduled_for` 唯一标识定时时点，保证多实例和重复检查不会重复创建同一时点运行。
- 定时运行使用 `mode=AUTO`，手动运行使用 `mode=MANUAL`；页面分别显示“定时”和“手动”。
- 任意一步抛错时运行记录标记 `FAILED` 并保留错误摘要；不自动重试。
- 失败或中断的定时时点保留对应运行记录，下一个 Cron 时点继续执行；用户可手动选择相同范围重新执行。
- 重跑使用确定性 `event_uid`、`result_id`、`cluster_id` 和 ReplacingMergeTree 收敛。
- 同一 `event_uid` 只保留一条决策，批量内与跨批重复都不会重复累计成员数。
- 结果聚合以决策表为事实来源；静态抑制事件不进入动态合并与评分。
- 重放把保留事件改为抑制时，旧结果的 `result_id` 仍进入受影响集合，运行结束重新聚合后写 `member_count=0` 墓碑；范围外结果不自动重算。
- 决策表和结果表不使用 `updated_at` 月分区，避免更新跨月后 `FINAL` 无法收敛。

### 3.1 首次安装

1. 上传归档并在插件管理页安装，由平台执行 `V001__init_denoise_1_0_0.sql` 并按 Meta 创建三张降噪表。
2. 在“静态白名单”页确认四条内置规则：内网低危成功事件、本地回环低危事件、BTW 0001 规则 `CS038501010500000000000100033068` 误报、考核测试靶机 IP（花溪/贵安）。
3. 启动推送任务，确认“降噪任务”页 Cron 配置和一次手动重放正常。

规则从下一次运行开始生效，历史结果不会自动重算；白名单只抑制对应标准事件的降噪分析，`denoise_btw_0001_controlled_event` 原始行仍保留，不做删除或改写。

## 4. 手动触发

`POST /runs` 只接受 `mode=MANUAL`：

- 必须提供 `from_time` 和 `to_time`，使用左闭右开 `[from_time, to_time)`。
- `from_time` 必须早于 `to_time`，`to_time` 不得晚于当前时间。
- 不限制时间跨度，不限制回溯 90 天；实际可处理范围受原始事件 90 天保留期限制。
- 运行中再次触发返回 409。
- 按受影响 `result_id` 重新聚合；旧结果失去全部成员时写入 `member_count=0` 墓碑。
- 不保存运行水位，也不会自动重算范围外历史结果。

手动重放示例：

```bash
curl -sS -X POST \
  -H "Authorization: Bearer ${ZENVIS_API_TOKEN}" \
  -H "Content-Type: application/json" \
  'http://127.0.0.1:8080/zenvis/api/v1/plugin/com.coolxer.plugin.denoise/runs' \
  -d '{"mode":"MANUAL","from_time":"2026-11-24T00:00:00Z","to_time":"2026-11-25T00:00:00Z"}'
```

## 5. 保留与清理

| 数据 | 保留 | 清理方式 |
| --- | --- | --- |
| 原始事件 `denoise_raw_event` | 90 天 | ClickHouse TTL |
| 决策 `denoise_event_decision` | 90 天 | ClickHouse TTL |
| 结果 `denoise_result` | 180 天 | ClickHouse TTL |
| 运行记录 `t_denoise_run` | 180 天 | Worker 每日清理非 `RUNNING` 记录 |
| 审计 `t_denoise_audit` | 180 天 | Worker 每日清理 |
| 静态规则 TTL | 按规则配置 | 新建默认永久；设置 TTL 时写 `expires_at`，编辑可选择保持原时间或重新计算；过期只停止匹配，记录保留至软删除 |

超过 90 天的结果仍可在 180 天内只读查看，但无法精确重算；迟到事件仍可追加到对应结果窗口。

## 6. 健康检查与排障

`GET /health` 返回：

- `mysql_ok`：MySQL 可用性
- `clickhouse_ok`：ClickHouse 可用性
- `lease_owner`、`lease_expires_at`
- `latest_run_status`、`latest_run_started_at`

常见问题：

| 现象 | 排查 |
| --- | --- |
| 定时任务未执行 | 检查 `/schedule` 的 `enabled`、Cron、下一次执行时间和 `t_denoise_schedule` 配置；查看最近一次定时运行是否为 `FAILED` 或 `INTERRUPTED` |
| 定时时点延迟 | 正常，若到点时已有手动或定时运行，调度器会等待并在结束后补跑最近一次；查看 `started_at - scheduled_for` |
| 范围查询有原文但结果未更新 | 检查静态白名单/上游处置是否命中、决策表最新 `decision` 与运行错误；静态抑制事件不进入动态阶段 |
| 手动触发返回 400 | 确认 `from_time < to_time` 且 `to_time` 不晚于当前时间；不限制 24 小时或 90 天 |
| 多实例只有一个在跑 | 正常，lease 保证单 runner；检查 `t_denoise_worker_lease.owner` |
| 运行长期 `RUNNING` | 检查实例是否存活；lease 过期后下一次运行会标记 `INTERRUPTED` |
| 结果成员数异常 | 确认没有按 `updated_at` 给决策/结果表加月分区；检查重放墓碑是否被查询过滤 |
| 页面写按钮不可用 | 检查 ZenVis 登录会话是否有效，以及 `GET /auth` 的 `can_write` |
| 时间显示偏差 | 外部标准事件和 API 使用 UTC RFC3339；MySQL 时间列保存 UTC 墙上时间，写入使用 `UTC_TIMESTAMP(3)`，不要用 JDBC `Timestamp` 绑定 DATETIME；ClickHouse 业务时间列使用 `DateTime64(3, 'Asia/Shanghai')`，VRL 与 Java 写入、查询参数和读取统一按 Asia/Shanghai 墙上时间。不要混用两套格式化函数，否则会产生 8 小时偏差 |

## 7. 容量基线

### 7.1 验收基线

- 默认生产验收：`1k–3k EPS`。
- 容量压测目标：`10k EPS`，持续 30 分钟并按 24 小时窗口估算单次定时任务负载。
- 定时任务按日窗口运行，验收重点是单次窗口在下一个计划时点前完成、无丢数且失败可定位；按日窗口执行，不提供微批延迟承诺。
- 手动触发按实际选择范围验收，范围越长，单次运行占用 lease 的时间越长。

### 7.2 10k EPS 的量级

```text
10,000 EPS × 86,400 秒 = 864,000,000 条/天
864,000,000 × 90 天 ≈ 77,760,000,000 条原文
```

上述仅计算原始事件。决策表按事件一行计算；结果表取决于降噪率、动态规则与窗口大小。即使命中率很高，结果量通常也显著低于原文，但不能默认忽略。

### 7.3 容量评估方法

1. 用真实字段分布和压缩率测量单行平均压缩后大小，不要只用未压缩 JSON 大小。
2. 分别估算原文、决策、结果三张表的 90/90/180 天容量。
3. 按分片数、副本数、TTL 合并压力和查询并发计算磁盘与 IO。
4. 记录压测环境的 ClickHouse 规格、分片/副本、磁盘类型、压缩率、实际 EPS、端到端延迟和积压曲线。
5. 若降噪率不足，`10k EPS + 180 天结果留存` 不具备默认部署可行性，需要缩短结果保留、提高降噪率或扩容。

### 7.4 扫描与排序风险

原始表为满足 `event_uid` 幂等收敛使用 `ORDER BY event_uid`，而时间窗批次按 `zenvis_insert_time + zenvis_id` 做 keyset 游标。Worker 已通过以下方式把单批内存与耗时控制在可运营范围：

- 每批分两步读取：先用 `event_uid, zenvis_insert_time, zenvis_id` 窄列做 keyset top-N 排序，得到本批结束游标；再用 `event_uid IN (同一子查询)` 回表读取 Worker 所需宽列。宽行不参与排序，避免触发 `MergeSorterSource` 或 `MEMORY_LIMIT_EXCEEDED`。百万级积压的窄列排序实测约百毫秒、数百 MiB。
- 读取批次时去掉 `FINAL`：`event_uid` 由接入侧保证唯一，批量内和跨批重复由决策表幂等兜底。
- 原始表不保存 `event_json`：详情页需要时由后端按字段实时重建，接入任务也不生成整条事件 JSON 副本。
- 回表设置 `max_threads = 4`，避免 8 GiB 实例上多线程读缓冲叠加；不要对宽行增加 `ORDER BY`。
- 页面「原始事件」列表同样分两步读取：先只看窄列排 `received_at` 取当页 `event_uid`，再按主键 `IN` 回表读宽列。直接对宽行 `FINAL` + `ORDER BY ... LIMIT` 会先合并全表宽行，是页面报「ClickHouse 原始事件查询不可用」的常见原因。
- 时间窗运行按 `event_time` 严格区间扫描，并用 `received_at` 前后 `DENOISE_SCAN_LATE_DAYS` 做分区裁剪；不限制批数，同一时间只有 lease 持有者执行，避免并发放大读压力。

1k–3k EPS 基线仍必须实测单批耗时。若压测发现扫描成本过高，优先评估按 `received_at` 缩小扫描范围、增加接入时间投影或引入独立接入序号表，而不是直接修改 `ORDER BY`，因为它是 `ReplacingMergeTree` 的去重键。

原始表按 `received_at` 月分区，跨月重放同一 `event_uid` 可能在不同分区各留一份副本，`FINAL` 不能跨分区去重；决策表的 `event_uid` 唯一决策仍能保证不重复累计成员数，但原文查询可能看到跨月重复。需要严格全局唯一原文时，应在接入侧保证 `event_uid` 不被跨月重复投递，或在查询侧增加按 `event_uid` 的聚合。

## 8. 运行边界

- 一个插件部署实例服务一个租户，不引入插件级多租户字段和 RBAC。
- 厂商 Syslog/CEF/LEEF 解析由外部适配器完成；插件只消费标准 JSON。
- 不执行 AI 判定、用户脚本、任意 SQL 或外部 URL 正则。
- 规则和评分 Profile 在每次运行开始时加载一次，修改从下一次运行生效。

## 9. BTW 原始日志与 1002 附件运维

denoise 自己读取 `/data/jmr/0001`–`/data/jmr/0004`，通过 `denoise-btw-file-to-kafka.yaml` 写入 `denoise-btw-raw-0001`–`denoise-btw-raw-0004`。文件是唯一数据源，两条 Kafka 下游链路分别完成标准事件转换和原始表入库；`1002` 样本包是独立附件链路。运维边界如下：

- **文件目录**：Vectum 必须挂载 `/data/jmr/0001`–`/data/jmr/0004`，并持久化 `/var/lib/vector`。checkpoint 丢失会重新读取全部历史文件并可能产生重复；同一内容不得同时以 `.csv` 和 `.txt` 副本出现在扫描目录。Vector 以换行符界定记录，日志行必须以换行符结尾，否则文件关闭时未完成行不会提交。
- **Topic**：预创建 `denoise-btw-raw-0001`–`denoise-btw-raw-0004`，生产者和两个消费者共用默认值；如需改名，通过 `DENOISE_BTW_RAW_TOPIC_0001`–`0004` 统一覆盖。
- **文件转发链路**：`denoise-btw-file-to-kafka.yaml` 使用 `read_from: beginning`，不设置年龄过滤，按行原样写入 Kafka，不解析字段。
- **标准事件链路**：`denoise-btw-file-ingest.yaml` 使用 `DENOISE_BTW_STANDARDIZE_GROUP_0001`–`0004`，输出 `denoise-event-raw`，再走 `denoise-event-ingest.yaml` 的统一校验和 `denoise_raw_event` 入库。
- **原始表链路**：`denoise-btw-raw-kafka-to-clickhouse.yaml` 使用 `DENOISE_BTW_TABLE_GROUP_0001`–`0004`，直接写入 `denoise_btw_0001`–`0004`。两条链路消费同一组 Topic，但消费组不同，可分别启停、回放和排障。
- **起消费位点**：两条消费链路均设置 `auto_offset_reset: earliest`。首次启动或消费组重建时会从最早位点读取，历史补数前应评估积压量与 ClickHouse 容量。
- **双重上限**：标准事件链路先限制原始行 1 MiB，转换后的标准 JSON（含 `raw_payload` 与 `ext`）还要再经 `denoise-event-ingest.yaml` 的 1 MiB 校验。接近上限的行可能通过适配器却因转换后变大被拒绝，此时进入 `denoise-event-dead-letter` 而不是 `denoise-file-dead-letter`。排查死信时两个主题都要看。
- **死信**：标准事件链路的字段数不符、时间非法、超过 1 MiB 进入 `denoise-file-dead-letter`（`DENOISE_FILE_DLQ_TOPIC`）；原始表链路的转换失败进入 `denoise-btw-raw-dead-letter`（`DENOISE_BTW_RAW_DLQ_TOPIC`）。两个主题都需提前创建，修复后的记录应重新写入对应原始 Topic，不要回放到死信主题。
- **凭据**：两条链路与标准事件任务均从 `${CLICKHOUSE_PASSWORD:-}` 读取密码，仓库内不保存真实凭据；部署时必须显式注入。
- **表结构**：四张原始表由 Meta 自动创建，`MergeTree()`、按 `zenvis_insert_time` 月分区、无 TTL。数据保留与分区清理由运维按 btw 同等策略负责。

### 9.1 1002 样本附件归档

`02_push-task/denoise-btw-1002-to-minio.yaml` 只处理 `/data/jmr/1002/**/*.tar.gz`，不处理 `1001`，也不解析日志内容。

- **目录**：默认 `/data/jmr/1002`，通过 `DENOISE_ATTACHMENT_DIR_1002` 覆盖；Vectum 容器必须可读写该目录。
- **目标**：默认桶 `denoise-attachments`、前缀 `denoise/1002`，分别通过 `DENOISE_ATTACHMENT_BUCKET`、`DENOISE_ATTACHMENT_KEY_PREFIX` 覆盖。桶不存在时任务会使用 S3 V4 签名尝试自动创建。
- **对象键**：`denoise/1002/<压缩包内第一个普通文件 basename>.tar.gz`；上传的是原始 `.tar.gz`，不解压。
- **进行中文件**：常驻 exec source 每轮只取最老的一个未归档文件，等待 5 秒且 size/mtime 不变后才上传；失败最多尝试 3 次，原文件保留，随后等待 10 秒进入下一轮。常驻模式避免 scheduled exec 的默认 10 秒进程超时中断大包或慢网络上传。
- **成功后**：原文件移动到同目录 `.uploaded/`，该目录不参与后续扫描；排查时可保留或按运维策略清理。
- **凭据与依赖**：Vectum 需注入并放行 `MINIO_ENDPOINT`、`MINIO_ROOT_USER`、`MINIO_ROOT_PASSWORD`、`AWS_REGION`；运行镜像需提供 curl >= 7.75、GNU `find`/`stat`、`tar` 和 `bash`。
- **下载链接**：0003 `malware_name` 指向 `denoise-attachments` 的 `denoise/1002/{malware_md5}.tar.gz`；修改桶或前缀时必须同步调整 Meta 链接。
