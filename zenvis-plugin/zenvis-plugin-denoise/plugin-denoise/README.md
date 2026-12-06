# 日志降噪插件

`com.coolxer.plugin.denoise` 以多源异构的安全日志为基础，提供通用的日志降噪提纯处理，链路确定、可解释、可重放：

当前版本 `1.0.0`，版本变化见 [CHANGELOG.md](CHANGELOG.md)。首版提供单遍内存降噪流水线、9 类静态白名单、动态去重与窗口合并、六维风险定级、降噪任务与只读 HTML 大屏。

1. **静态白名单过滤**：9 类白名单（含事件指纹、事件UID）与上游处置状态；静态规则支持 TTL、永久有效和撤销，编辑默认保留原过期时间；事件详情“标记已处理”可快捷创建事件UID或指纹白名单，默认 7 天。命中只写抑制决策，其余事件在内存中直接进入动态分析。
2. **动态降噪分析**：精确去重与固定时间窗口行为合并。
3. **风险定级**：六维 100 分评分与 P0–P3 风险优先级筛选。

插件不解析厂商 Syslog/CEF/LEEF，不执行 AI 判定、用户脚本、任意 SQL 或外部正则。厂商原始日志由外部适配器转换为标准 JSON 后写入 Kafka。

## 能力入口

| 能力 | 入口 |
| --- | --- |
| 插件 API | `/api/v1/plugin/com.coolxer.plugin.denoise` |
| 低代码应用 | `com.coolxer.plugin.denoise.app` |
| 大屏看板 | `com.coolxer.plugin.denoise.dashboard.overview`（“日志降噪态势”） |
| 菜单 | `POLICY_CONFIG` 与 `LOW_CODE_APP` |
| 标准事件 Topic | `${DENOISE_EVENT_TOPIC:-denoise-event-raw}` |
| 死信 Topic | `${DENOISE_DLQ_TOPIC:-denoise-event-dead-letter}` |
| BTW 原始 Topic | `${DENOISE_BTW_RAW_TOPIC_0001}`–`${DENOISE_BTW_RAW_TOPIC_0004}`，默认 `denoise-btw-raw-0001`–`denoise-btw-raw-0004` |
| BTW 原始文件 | `/data/jmr/0001`–`/data/jmr/0004` 下的 `*.csv`、`*.txt` |
| BTW 标准化死信 | `${DENOISE_FILE_DLQ_TOPIC:-denoise-file-dead-letter}` |
| BTW 原始表死信 | `${DENOISE_BTW_RAW_DLQ_TOPIC:-denoise-btw-raw-dead-letter}` |
| 样本附件桶 | `${DENOISE_ATTACHMENT_BUCKET:-denoise-attachments}` |
| 原始事件保留 | 90 天 |
| 决策明细保留 | 90 天 |
| 降噪结果保留 | 180 天 |

## 页面入口

低代码应用提供降噪总览、原始事件、降噪结果、静态白名单、动态规则、评分 Profile 和降噪任务页面。高风险结果统一在“降噪结果”页查看：将优先级筛选为 `P0/P1`，列表可直接查看风险分、数据源和优先级原因；点击详情可查看六维研判（雷达图和逐维进度条）与聚合明细（计数卡、实体覆盖图和实体样本标签），成员事件和逐事件决策仍以表格复核。聚合明细不展示成员事件ID样本；源IP、目的IP 样本可带当前结果时间窗跳转 IP 统计页。插件不提供独立的“风险优先级队列”页面。

“大屏看板”列表提供“日志降噪态势”：默认展示最近一轮运行，可切换最近 20 轮或通过 `run_id` 深链定位。单轮桑基图展示“原始事件 → 静态抑制 / 动态分析 → 单成员结果 / 合并簇成员”；优先级、数据源和小时趋势按选中运行的时间范围查询，统一标注为“本轮时间窗结果”。运行状态为 `RUNNING` 或范围超过 31 天时不请求统计接口，只展示运行记录与提示。看板为只读，不新增菜单入口。

“降噪任务”页维护一个全局默认任务：默认按 Cron `10 0 * * *`（Asia/Shanghai）执行，按计划时刻向前 24 小时读取 `event_time` 数据；可调整执行时间与开始/结束偏移，并保留手动触发，手动范围不设 API 跨度或回溯上限，仅要求结束时间不晚于当前时间。任务详情的“关联查询入口”分别打开原始事件、静态白名单和降噪结果页面，使用低代码应用 `page` 深链定位目标页。

除接收标准事件外，插件从 `/data/jmr/0001`–`/data/jmr/0004` 读取 BTW 原始日志，按行原样写入 `denoise-btw-raw-0001`–`denoise-btw-raw-0004`，再通过两个独立消费任务分别做标准化和原始表入库：

1. **文件转发**：`denoise-btw-file-to-kafka.yaml` 监听四个目录下的 CSV/TXT，首次读取全部历史文件，后续按 Vector checkpoint 续读。
2. **标准事件转换**：按 74/74/79/54 字段把 `|++|` 分隔的定长文本转换为标准事件，写入 `denoise-event-raw`，再由 `denoise-event-ingest.yaml` 统一校验入库。
3. **原始表入库**：按 btw 数据字典转换后写入 `denoise_btw_0001`–`denoise_btw_0004` 四张元数据表，失败记录进入 `denoise-btw-raw-dead-letter`。

两条消费链路使用独立消费组，可分别启停。BTW `1002` 样本附件仍由 `denoise-btw-1002-to-minio.yaml` 监听 `/data/jmr/1002` 并归档到 MinIO。

样本附件归档默认写入 `denoise-attachments` 桶的 `denoise/1002/` 前缀。可通过 `DENOISE_ATTACHMENT_DIR_1002`、`DENOISE_ATTACHMENT_BUCKET`、`DENOISE_ATTACHMENT_KEY_PREFIX` 覆盖目录、桶和前缀；上传依赖 `MINIO_ENDPOINT`、`MINIO_ROOT_USER`、`MINIO_ROOT_PASSWORD`、`AWS_REGION`，并要求 curl >= 7.75、GNU `find/stat`。

## 目录

```text
plugin-denoise/
  00_doc/                    设计与运维文档
  01_meta/                   ClickHouse 实体与属性
  02_push-task/              标准事件、BTW 原始 Topic、原始表入库、1002 附件归档与 DLQ
  03_api/                    迁移脚本与构建期动态 JAR
  04_ui/app/                 低代码应用页面
  04_ui/detail-event/        原始事件详情页
  04_ui/detail-result/       降噪结果详情页
  04_ui/detail-run/          降噪任务详情页
  04_ui/detail/              BTW 原始日志详情页
  04_ui/ip-statistics/       BTW IP 统计页
  04_ui/html-page/           日志降噪态势 HTML 大屏
  05_dashboard/              日志降噪态势看板注册
  06_menu/                   配置入口与应用菜单
  07_mcp/                    首版空配置
  08_rag/                    首版占位
  09_skill/                  首版占位
  index.json                 插件清单
  icon.png                   插件图标
```

## 快速开始

1. 在部署环境创建 `denoise-btw-raw-0001`–`denoise-btw-raw-0004`、`denoise-event-raw`、`denoise-event-dead-letter`、`denoise-file-dead-letter` 与 `denoise-btw-raw-dead-letter` Kafka Topic。准备 `denoise-attachments` 桶或允许任务自动创建。
2. 安装插件；`03_api/migrations/mysql/V001__init_denoise_1_0_0.sql` 由平台在安装时自动执行，不要手工执行。V001 创建 `t_denoise_rule`、`t_denoise_score_profile`、`t_denoise_run`、`t_denoise_schedule`、`t_denoise_worker_lease`、`t_denoise_audit` 六张运行/配置表，并写入默认评分 Profile、三条动态规则和四条静态白名单。Meta 同时创建 `denoise_raw_event`、`denoise_event_decision`、`denoise_result` 三张降噪表和四张 BTW 原始表。
3. 启动 `02_push-task/denoise-event-ingest.yaml` 接入任务。
4. 如需接入 BTW 原始日志，启动 `02_push-task/denoise-btw-file-to-kafka.yaml` 读取文件，再启动 `02_push-task/denoise-btw-file-ingest.yaml` 完成标准事件转换，并按需启动 `02_push-task/denoise-btw-raw-kafka-to-clickhouse.yaml` 写入四张原始表。
5. 如需通过详情页下载 0003 恶意样本，确保 Vectum 可读取 `/data/jmr/1002` 并启动 `02_push-task/denoise-btw-1002-to-minio.yaml`。
6. 使用已登录的 ZenVis 用户访问配置页面；自动化场景使用 API Bearer。
7. 在“静态白名单”“动态规则”“评分 Profile”页面建立首批配置。
8. 在“降噪结果”页筛选 `P0/P1` 查看高风险结果，通过详情复核评分与决策。
9. 在“降噪任务”页启用并配置默认 Cron 定时任务；需要补数时使用“手动触发”选择任意历史时间范围。

## 文档

- [版本变更](CHANGELOG.md)
- [文档索引](00_doc/README.md)
- [标准事件契约](00_doc/01-standard-event-contract.md)
- [适配器示例](00_doc/02-adapter-examples.md)
- [数据模型与 DDL](00_doc/03-data-model-and-ddl.md)
- [条件 DSL 与规则](00_doc/04-condition-dsl-and-rules.md)
- [REST API 与权限](00_doc/05-api-and-rbac.md)
- [运行、容量与排障](00_doc/06-operations-and-capacity.md)
- [测试与验收](00_doc/07-testing-and-validation.md)

## 首版边界

- 一个插件部署实例服务一个租户，不引入插件级多租户字段与 RBAC。
- 规则与评分 Profile 修改从下一次运行生效，不自动重算历史结果；可在原始事件保留期内手动重放，API 不另设跨度上限。
- 原始事件先入库，再分析；静态抑制事件只写决策记录，不进入动态合并与评分。
- 静态层只做白名单过滤；抑制审计覆盖白名单和上游已处理，动态合并在结果详情查看。
- 高风险结果不设独立队列页，统一在“降噪结果”页通过 `priority=P0,P1` 筛选。
- 10k EPS 是容量压测目标，默认生产验收基线为 1k–3k EPS。容量数据必须结合真实 ClickHouse 分片、副本与压缩率评估。
