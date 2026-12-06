# 日志降噪插件变更记录

## 1.0.0 - 2026-12-01

### 初始版本

- 首版提供单遍内存降噪流水线：原始事件先入库，静态白名单与上游处置状态判断后，保留事件直接进入动态去重/合并，运行结束统一聚合结果。
- 静态层提供日志源、IP/网段、主机/资产、账号、检测规则、事件内容、事件指纹、事件UID 和组合自定义 9 类白名单，支持优先级、TTL、永久有效、停用、撤销和命中审计。
- 动态层提供 `EXACT_DUPLICATE` 精确去重与 `TIME_WINDOW_GROUP` 固定窗口合并；动态规则只处理静态保留事件。
- 六维风险评分总分 100，输出 P0–P3 优先级、评分明细和可解释的优先级原因。
- 提供降噪总览、原始事件、降噪结果、静态白名单、动态规则、评分 Profile、降噪任务页面，以及只读“日志降噪态势”HTML 大屏。
- 定时任务默认每天 `00:10`（Asia/Shanghai）执行；支持任意历史范围手动触发、重跑墓碑和运行审计。
- 接入 BTW `0001–0004` 原始日志、标准事件转换、原始表入库和 `1002` 样本附件归档。

### 内置规则

- 默认评分 Profile。
- 三条动态规则：专题任务按规则与流合并、同源同目标威胁告警合并、完全重复告警去重。
- 四条静态白名单：内网低危成功事件、本地回环低危事件、BTW 0001 规则 `CS038501010500000000000100033068` 误报、考核测试靶机 `211.139.3.172` / `117.187.9.94`（源或目的 IP）。

### 数据基线

- MySQL 仅一个 `V001__init_denoise_1_0_0.sql`，创建 `t_denoise_rule`、`t_denoise_score_profile`、`t_denoise_run`、`t_denoise_schedule`、`t_denoise_worker_lease`、`t_denoise_audit` 六张表。
- ClickHouse 创建 `denoise_raw_event`、`denoise_event_decision`、`denoise_result` 三张降噪表和 `denoise_btw_0001`–`denoise_btw_0004` 四张 BTW 原始表。

### 验证

- 144 项单元与契约测试全部通过。
- `./build.sh` 生成 `com-coolxer-plugin-denoise-1.0.0.tar.gz` 和 `03_api/extend-denoise-1.0.0.jar`。
