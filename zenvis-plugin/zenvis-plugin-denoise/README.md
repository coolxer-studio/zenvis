# zenvis-plugin-denoise

日志降噪插件，包名 `com.coolxer.plugin.denoise`，版本 `1.0.0`。

插件以多源异构的安全日志为基础，提供通用的日志降噪提纯处理：消费外部适配器写入 Kafka 的标准 JSON 安全事件，按“静态白名单过滤 → 动态去重合并 → 六维风险定级”输出可解释的 P0–P3 结果，并保留原始事件、逐事件决策、静态命中审计与降噪任务运行记录。首版采用单遍内存流水线：未命中白名单的事件不写中间交接表，运行结束统一聚合受影响结果；同时提供降噪总览、原始事件、降噪结果、静态白名单、动态规则、评分 Profile、降噪任务页面和只读“日志降噪态势”HTML 大屏。

版本变化见 [plugin-denoise/CHANGELOG.md](plugin-denoise/CHANGELOG.md)。

## 目录

```text
zenvis-plugin-denoise/
  build.conf                    构建配置
  build.sh / build.ps1          构建脚本
  extend-denoise/               动态 API（Spring Boot 薄 JAR）
  plugin-denoise/
    00_doc/                     契约、数据模型、DSL、API、运维、测试
    01_meta/                    ClickHouse 9501–9507 实体（9501–9503 降噪表，9504–9507 BTW）
    02_push-task/               BTW 文件转 Kafka、标准事件、原始表入库、1002 附件归档与 DLQ
    03_api/                     MySQL 迁移；构建期生成动态 JAR
    04_ui/                      低代码应用、详情页与 HTML 大屏（html-page/）
    05_dashboard/               日志降噪态势 HTML 看板
    06_menu/                    配置入口与应用菜单
    07_mcp/                     首版空配置
    08_rag/                     首版占位
    09_skill/                   首版占位
    index.json                  插件清单
    icon.png                    插件图标
```

## 构建

```bash
cd zenvis-plugin/zenvis-plugin-denoise
JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
  ./build.sh
```

产物：`com-coolxer-plugin-denoise-1.0.0.tar.gz`。

测试：

```bash
cd zenvis-plugin/zenvis-plugin-denoise/extend-denoise
JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
  mvn clean test
```

## 部署要点

1. 创建 Kafka Topic：`denoise-btw-raw-0001`–`denoise-btw-raw-0004`、`denoise-event-raw`、`denoise-event-dead-letter`、`denoise-file-dead-letter` 与 `denoise-btw-raw-dead-letter`。
2. 为 Vectum 挂载 `/data/jmr/0001`–`/data/jmr/0004` 和 `/data/jmr/1002`，持久化 `/var/lib/vector`；注入 `MINIO_ENDPOINT`、`MINIO_ROOT_USER`、`MINIO_ROOT_PASSWORD`，并放行 `AWS_REGION`、`DENOISE_ATTACHMENT_DIR_1002`、`DENOISE_ATTACHMENT_BUCKET`、`DENOISE_ATTACHMENT_KEY_PREFIX`。
3. 安装插件；`plugin-denoise/03_api/migrations/mysql/V001__init_denoise_1_0_0.sql` 由平台在安装时自动执行，不要手工执行。V001 创建六张运行/配置表，并写入默认评分 Profile、三条动态规则和四条静态白名单；Meta 同时创建三张 ClickHouse 降噪表和四张 BTW 原始表。
4. 启动 `plugin-denoise/02_push-task/denoise-event-ingest.yaml`；如需接入 BTW，再启动 `denoise-btw-file-to-kafka.yaml`、`denoise-btw-file-ingest.yaml` 和（按需）`denoise-btw-raw-kafka-to-clickhouse.yaml`；如需归档 0003 样本附件，启动 `denoise-btw-1002-to-minio.yaml`。
5. 使用已登录的 ZenVis 用户访问配置页面；自动化调用使用 API Bearer。
6. 在低代码页面配置静态规则、动态规则和评分 Profile。
7. 默认每天 `00:10`（Asia/Shanghai）执行一次定时降噪，处理计划时刻向前 24 小时的数据；Worker 每 30 秒检查一次 Cron 时点，停机恢复后只补跑最近一个到期时点。
8. 在大屏看板中打开“日志降噪态势”，选择最近轮次查看单轮桑基图、KPI、优先级、数据源和小时趋势。

## 关键约束

- 原始事件 90 天；决策 90 天；结果 180 天。
- 决策/结果表按业务键 Replacing，不使用 `updated_at` 月分区。
- 定时与手动运行均按 `event_time` 左闭右开范围重新降噪，并使用 `received_at` 前后各 `DENOISE_SCAN_LATE_DAYS`（默认 7 天）做分区裁剪；不设 API 跨度或回溯上限，结束时间不得晚于当前时间。
- 首版不包含 AI 判定、用户脚本、任意 SQL、外部 URL 正则、MCP、RAG 或 Skill 能力。
- 默认生产验收基线 1k–3k EPS；10k EPS 仅作为容量压测目标。
- 静态层只做白名单过滤；9 类白名单规则支持 TTL、永久与撤销，编辑默认保留原过期时间；事件详情可快捷创建指纹/事件UID白名单；命中事件不进入动态分析，动态规则也不产生 `SUPPRESSED`。
- 详情页 `event_json` 由后端按标准字段、`raw_payload`、`labels`、`ext` 实时重建，不保证与接入时 JSON 字节级一致；厂商原始内容以 `raw_payload` 为准。
- 大屏看板只读复用 `/runs`、`/runs/{run_id}` 与 `/stats/*`，按单轮运行展示；统计面板统一标注“本轮时间窗结果”，不新增后端聚合接口或菜单入口。

完整设计见 [插件文档](plugin-denoise/00_doc/README.md)。
