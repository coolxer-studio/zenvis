# Issue 归纳报告 — 2026-12-13 20:28:43 +0800

本报告由 `$zenvis-issue-workflow` 的 `report` 模式生成，仅包含脱敏后的需求摘要。
报告生成阶段不会修改代码、标签或 issue 状态。

## 代码核对结论

- `github#2`、`github#3`：同一问题的重复 issue，当前 `main` 已由 `fd4b090` 修复，相关 Playwright 用例已存在，建议验证后关闭。
- `gitee#IKU9MD`：已由 `50accd6` 修复，提交带 `Gitee-Closes` trailer 但 issue 仍未关闭，建议确认后关闭。
- `gitee#IKSK5D`：工作流测试 issue，当前审批卡快照恢复和实时事件用例已覆盖，建议验证后关闭。
- `github#6`：仍需处理。删除最后一个 Meta 文件/目录后 `MetaDataServiceImpl` 以“零实体”抛错，文件已删除但操作返回失败。
- `github#1`：仍需定位。最接近的代码是 `DashboardMcpTool`/`DataAppMcpTool` 的阶段守卫，需要具体工具名和当前阶段日志。
- `gitee#IKVCV0`：仍需处理。外部 MCP 通道遇到 `ASK` 策略会阻塞等待本地审批，通用 Agent 无法收到审批卡。
- `gitee#IKSGM9`：仍需确认是预期拦截还是方案状态丢失；当前代码已有细分校验码，不应直接移除图表验证。

## 审核方式

1. 删除整个 issue 标题块表示不执行该 issue。
2. 修改“修复范围”和“验收标准”表示按修改后的内容执行。
3. 编辑完成后，在对话中明确说“按这份报告修复”，才会进入执行阶段。

## 汇总

| 平台 | 数量 | 分类 |
| --- | ---: | --- |
| github | 4 | 缺陷 4 |
| gitee | 4 | 缺陷 4 |

## 分平台报告

- [GitHub](github.md)
- [Gitee](gitee.md)

## 执行清单

下列清单仅用于概览；实际删减必须在 `github.md` 或 `gitee.md` 中完成，脚本只解析这两个平台文件。

- [ ] github#6 — java.lang.IllegalArgumentException: 未加载到任何检索实体，元数据文件:
- [ ] github#3 — 修复 DIH 等待补充信息提示被截断及转义换行失效
- [ ] github#2 — 修复 DIH 等待补充信息提示被截断及转义换行失效
- [ ] github#1 — 数据大屏智能体使用的时候报错提示，当前工作流程阶段不允许执行
- [ ] gitee#IKVCV0 — zenvis作为mcp server的时候审批策略无法在通用agent中被提示，或出现mcp调用卡住的错误感官
- [ ] gitee#IKU9MD — 手动创建数据推送服务的时候不应该配置平台门禁限制
- [ ] gitee#IKSK5D — 测试 issue：验证 Gitee issue 工作流
- [ ] gitee#IKSGM9 — 临时图表智能体会提示“查询方案未批准或本轮数据 MCP 未成功“
