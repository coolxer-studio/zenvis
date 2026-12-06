# 测试与验收

## 1. 单元测试

测试工程位于 `extend-denoise`。本机默认 Maven 可能使用高于 Java 17 的 JDK，Mockito/Byte Buddy 在 Java 26 下不稳定，执行测试时显式指定 Java 17：

```bash
cd zenvis-plugin/zenvis-plugin-denoise/extend-denoise
JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
  mvn clean test
```

当前 20 个测试类、144 个测试，全部通过。测试覆盖：

| 测试类 | 覆盖点 |
| --- | --- |
| `ConditionEvaluatorTest` | AND/OR、全部操作符、CIDR、忽略大小写、深度/条件数/正则限制 |
| `FingerprintServiceTest` | 指纹排除 `event_uid`/`received_at`、时间等价、确定性 ID |
| `WhitelistRuleCompilerTest` | 9 类白名单编译、指纹/事件UID、数据源范围、裸 IP 归一化、多值 OR、非法字段/CIDR/正则/空值、custom 透传 |
| `RuleServiceTest` | typed 编译、`rule_config` 往返、TTL/永久/过期状态、省略生命周期保留过期时间、撤销终态与禁止更新/启用/重排、事件快捷标记、未知类型拒绝、类型大小写规范化 |
| `StaticRuleServiceTest` | 9 类白名单优先、指纹/事件UID命中、上游已处理兜底、未知规则类型忽略 |
| `DynamicRuleServiceTest` | 精确去重、时间窗口、迟到事件、确定性 `cluster_id` |
| `RiskScoringServiceTest` | 六维合计 100、默认映射、阈值边界、无强制 P0 |
| `DenoisePipelineTest` | 静态抑制不进入动态、保留事件不经过交接表、跨批动态合并、单事件结果、1000 成员上限、200 样本上限、重放墓碑、重复聚合不重复计数 |
| `DenoiseWorkerTest` | 手动触发校验、跨实例 lease 冲突、审计失败释放 lease、`event_time` 严格区间与 `received_at` 粗过滤、脏结果分片聚合、定时时点补跑与幂等、忙时等待不排队、失败时点不自动重试 |
| `ClickHouseDenoiseRepositoryTest` | `event_json` 语义重建、UTC 时间、`raw_payload` 保留、`labels`/`ext` JSON 解析与空值 |
| `RuntimeRepositoryTest` | 运行结束更新语句包含完整统计字段且无悬空逗号 |
| `ScheduleServiceTest` | 5 段 Cron、Asia/Shanghai、下一次/最近到期时点、默认窗口、非法 Cron 与偏移校验 |
| `RunServiceTest` | 运行详情范围、计划时点、持续时长与不存在记录 |
| `AuthServiceTest` | 匿名只读、页面登录与 API Bearer 写权限、审计身份 |
| `ApiModelsJsonTest` | 请求/响应 snake_case 序列化、调度配置、运行范围与计划时点字段 |
| `PayloadBase64DecoderTest` | 标准/URL-safe Base64、Data URI、逗号分隔、非法值、完整长文本与载荷类型识别 |
| `PayloadDecodeControllerTest` | 解码接口标准/URL-safe/逗号分隔/空请求/非法值/完整长文本 |
| `MetaContractTest` | 7 个 Meta 实体（降噪表 9501–9503、BTW 9504–9507）、TTL 与无 TTL 表结构、无过滤表/`event_json`/历史字段、静态白名单页双 Tab 与生命周期入口、详情/IP/样本下载链接、降噪任务页与调度接口、关联查询入口 `page` 深链、结果详情六维/聚合可视化与原始 JSON 移除、成员事件ID样本移除、结果页高风险列、1 个 HTML_PAGE 看板与相对 `html_path`、五个接入 YAML、任务清单、单个 V001 基线与四条内置白名单条件 |
| `TimeSupportTest` | ClickHouse Asia/Shanghai 格式化/解析、显式 offset、截断小数位与 MySQL UTC 时间格式化 |

## 2. JSON / YAML / Meta 校验

```bash
cd zenvis-plugin/zenvis-plugin-denoise/plugin-denoise
find . -name '*.json' -not -path './03_api/*' -print0 \
  | xargs -0 -n1 python3 -m json.tool > /dev/null
```

接入任务必须在与 vectum 一致的 Vector 0.62.0 下编译并跑单元测试。0.62 默认禁止 `${...}` 插值，需要显式打开；否则会先报 `sinks.*: invalid uri character`。

```bash
cd zenvis-plugin/zenvis-plugin-denoise/plugin-denoise
for cfg in denoise-event-ingest.yaml denoise-btw-file-ingest.yaml \
  denoise-btw-raw-kafka-to-clickhouse.yaml denoise-btw-1002-to-minio.yaml; do
  docker run --rm \
    -e VECTOR_DANGEROUSLY_ALLOW_ENV_VAR_INTERPOLATION=true \
    -v "$(pwd)/02_push-task:/cfg:ro" \
    timberio/vector:0.62.0-debian test "/cfg/${cfg}" || exit 1
done

docker run --rm \
  -e VECTOR_DANGEROUSLY_ALLOW_ENV_VAR_INTERPOLATION=true \
  -v "$(pwd)/02_push-task:/cfg:ro" \
  timberio/vector:0.62.0-debian validate --skip-healthchecks \
  --dangerously-allow-env-var-interpolation \
  /cfg/denoise-btw-file-to-kafka.yaml
```

预期结果：`denoise-event-ingest.yaml` 6 个用例通过，`denoise-btw-file-ingest.yaml` 9 个用例通过，`denoise-btw-raw-kafka-to-clickhouse.yaml` 8 个用例通过，`denoise-btw-1002-to-minio.yaml` 1 个用例通过；`denoise-btw-file-to-kafka.yaml` 通过 `vector validate`。

开发阶段还使用提供的四个 v3.0 样本做了全量验证：`0001` 57 行、`0002` 158 行、`0003` 12 行、`0004` 1 行，共 228 行。每行都分别通过原始表映射和标准事件转换，字段数固定为 74/74/79/54。另用临时 file source → file sink 配置验证文件转发，228 行输出与输入逐字节一致；`0004` 样例原文件无末尾换行，按日志落盘要求补齐换行后参与验证。该验证使用临时测试配置，不进入插件交付包。

`MetaContractTest` 还会检查：

- 实体 ID 固定为 `9501–9507`，属性 ID 使用对应前缀且唯一；Meta 只含 9501–9503 三张降噪表。
- 不存在 `denoise_filtered_event`，也不存在 `event_json`、`processed_marker_id`、`force_escalate` 属性。
- 三张降噪表都存在 TTL/排序列，TTL 列是非 Nullable `DateTime`；四张 BTW 表为 `MergeTree()`、按 `zenvis_insert_time` 月分区、无 TTL，业务时间列为 `DateTime`。
- 详情页/IP 统计页存在，只引用 `denoise_btw_0001–0004`，不残留 btw 插件页面或实体；`event_id`、IP 字段和 `0003` 样本下载链接指向正确目标。
- 低代码页面引用的 `file_name` 都存在，事件/结果/降噪任务详情页和任务详情入口存在；运行页标题为“降噪任务”，包含 `/schedule` 配置接口；静态白名单页包含“白名单规则”和“命中审计”两个 Tab，包含 9 类白名单与 TTL/撤销入口；页面只保留这两个 Tab，不提供独立抑制审计页、已处理指纹页或风险优先级队列页，结果页包含 `source_name` 和 `priority_reason` 列。
- 结果详情不包含 JSON 组件或成员事件ID样本，包含六维雷达图、聚合计数、实体覆盖图、实体样本和 IP 统计链接；任务详情的三个关联查询入口分别使用 `page=/events`、`page=/static-rules`、`page=/results`。
- 菜单使用 `POLICY_CONFIG` 与 `LOW_CODE_APP`，应用 code 一致。
- 五个接入 YAML 中，四个带用例的 YAML 分别包含 6、9、8、1 个测试；前三者声明 DLQ 输出。新增文件转发任务校验四个 CSV/TXT source、全量历史读取、`device_and_inode` 指纹、四个 Kafka sink、`raw_message` 和确认机制。
- 标准事件转换与原始表入库任务消费同一组 `denoise-btw-raw-*`，使用不同消费组与 `earliest`。
- 1002 附件任务只有一个常驻 exec source，每轮处理后休眠 10 秒，只扫描 `/data/jmr/1002`，默认写入 `denoise-attachments/denoise/1002/`，不解压上传并保留 `.uploaded` 成功移动语义。
- MySQL 基线 `V001__init_denoise_1_0_0.sql` 是唯一迁移，创建六张运行/配置表，并写入默认评分 Profile、动态规则和四条白名单种子（内网低危成功、本地回环低危、BTW 0001 规则误报、考核测试靶机 IP）；不存在旧标记表、水位表、过滤表或水位列。

### 2.1 大屏看板

`05_dashboard/config.json` 必须只注册一个 `HTML_PAGE` 看板：

- `code` 固定为 `com.coolxer.plugin.denoise.dashboard.overview`。
- `html_path` 使用相对路径 `denoise-overview.html`，对应文件 `04_ui/html-page/denoise-overview.html` 必须存在。
- `06_menu/config.json` 保持 `POLICY_CONFIG` 与 `LOW_CODE_APP` 2 项，不新增侧边菜单入口。

浏览器验收重点：

- 最近一轮数据应与运行记录一致：扫描、抑制、保留、合并成员和合并簇同时出现在 KPI 与桑基图。
- 桑基图合并分支为 `min(merged_events, kept_events)`；`merged_events > kept_events` 时显示重放/迟到事件说明。
- 切换最近轮次和 URL `run_id` 深链后，页面只刷新选中运行；手动刷新和 60 秒自动刷新可暂停/恢复。
- `RUNNING` 状态不请求 `/stats/*`，自动刷新间隔为 15 秒；范围超过 31 天时统计面板显示限制说明。
- 在 `1920×1080`、`1366×708`、`1920×600` 下无整体纵向滚动，长列表在面板内部滚动，桑基图在 resize 后重绘。
- 登录失效、接口 500、无运行和空数据状态均有明确提示，不把动态字符串直接拼接为未转义 HTML。

## 3. 构建与归档

```bash
cd zenvis-plugin/zenvis-plugin-denoise
JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
  ./build.sh
```

构建脚本会：

1. 从 `index.json` 读取版本与包名。
2. 校验 `extend-denoise/pom.xml` 版本一致。
3. 执行 `mvn clean package`，拒绝包含 `BOOT-INF` 的胖 JAR。
4. 把薄 JAR 放入 `plugin-denoise/03_api/`。
5. 生成 `com-coolxer-plugin-denoise-1.0.0.tar.gz`。
6. 拒绝归档中的 `.git`、`api-src`、`target`、`.DS_Store`、`build.log` 和嵌套 tar。

归档检查：

```bash
tar -tzf com-coolxer-plugin-denoise-1.0.0.tar.gz
tar -tzf com-coolxer-plugin-denoise-1.0.0.tar.gz \
  | grep -E '(^|/)(\.git|api-src|target)(/|$)|(^|/)\.DS_Store$|build\.log$|\.tar\.gz$' \
  && echo '归档包含不允许的文件' && exit 1 || true
```

## 4. 仓库检查

```bash
cd /Users/qihaha/Documents/cabin/qihaha/zenvis
git diff --check
git status --short
```

确认只包含本插件新增文件，不混入 `risk`、`sentinel`、`market-plugins.json` 或其他工作树中与本任务无关的未提交修改。

## 5. 性能验收

性能测试必须在接近生产的 ClickHouse/MySQL/Kafka 环境执行，并记录：

| 指标 | 1k EPS | 10k EPS |
| --- | --- | --- |
| 持续产生数据 | 30 分钟 | 30 分钟 |
| 24 小时窗口估算量 | 8640 万条 | 8.64 亿条 |
| 单次日窗口完成 | 下一个计划时点前 | 下一个计划时点前 |
| 定时时点延迟 | 记录 `started_at - scheduled_for` | 记录 `started_at - scheduled_for` |
| 丢数 | 0 | 0 |
| 错误/DLQ | 可解释 | 可解释 |

同时记录 ClickHouse 规格、分片/副本、磁盘类型、原始/决策/结果三张表的压缩后容量、结果量、实际降噪率和 Worker 单批耗时。10k EPS 的容量测算见 [运行、容量与排障](06-operations-and-capacity.md)。

## 6. 当前未执行的验证

- 未连接真实 MySQL/ClickHouse/Kafka 做端到端集成测试；单元测试使用 Mock 的 ClickHouse Repository。
- 未执行 1k/10k EPS 压测；容量数字为设计测算，不是实测值。
- 未在 ZenVis 平台实际安装 1.0.0 并验证全新库只创建三张降噪表/六张 MySQL 表、单个 V001 内置白名单、Cron 定时触发、手动任意范围、忙碌时补跑、降噪任务页保存配置和详情页展示；JSON/YAML 结构、页面引用、接口路径和单元行为已做静态与自动化校验。
- 未连接真实 MinIO 执行 1002 附件上传；已校验 YAML 结构、shell 语法和归档日志转换。
