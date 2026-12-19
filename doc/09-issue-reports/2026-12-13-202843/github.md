# GitHub Issue 报告

- 生成时间：2026-12-13T20:28:43+08:00
- 范围：`github` 全部 open issue，已过滤 Pull Request。
- 数量：4

## github#6 — java.lang.IllegalArgumentException: 未加载到任何检索实体，元数据文件:
- 状态：open
- 标签：无
- 原始链接：https://github.com/coolxer-studio/zenvis/issues/6
- 作者：coolxer-studio
- 更新时间：2026-11-10T09:22:16Z
### 需求摘要
<img width="1920" height="747" alt="Image" src="https://github.com/user-attachments/assets/fbb9865d-e314-4fcb-b310-46d963a57974" />
报错： [http-nio-11001-exec-8] ERROR com.coolxer.service.config.impl.ConfigServiceImpl - reload Meta after config delete failed!
java.lang.IllegalArgumentException: 未加载到任何检索实体，元数据文件: ../deploy/open_config/meta_config
at com.coolxer.service.retrieval.impl.MetaDataServiceImpl.invalid(MetaDataServiceImpl.java:315)
at com.coolxer.service.retrieval.impl.MetaDataServiceImpl.buildSnapshot(MetaDataServiceImpl.java:196)
at com.coolxer.service.retrieval.impl.MetaDataServiceIm…
代码核对：删除配置后 `ConfigServiceImpl.applyMetaOperation` 会调用 `reloadMetaDataOrThrow`；`MetaDataServiceImpl.buildSnapshot` 在 `meta_config` 下已没有任何实体时抛出上述异常（`MetaDataServiceImpl.java:196`）。此时文件或目录已经删除，但操作结果被改成失败，运行快照仍停留在删除前状态，形成“删除已生效但页面提示失败”的不一致。提交 `1373489` 只补充了目录递归删除参数，没有处理“零实体 Meta”这一分支。
### 修复范围
- 明确零实体 Meta 的产品语义：允许空快照，或在删除最后一个实体文件/目录前拒绝操作；不要继续把“已删除但重载失败”作为成功删除返回。
- 如选择拒绝：在 `ConfigServiceImpl.deleteEntry` 落盘前检查删除后是否仍有实体，拒绝时不得改动文件系统。
- 如选择允许空快照：在 `MetaDataServiceImpl.buildSnapshot` 区分“删除后合法为空”和“启动/校验时文件缺失”，并同步 ClickHouse Schema 刷新行为。
- 无论采用哪种方案，都要保证删除结果、运行快照和 Schema 三者一致；补充删除最后一个 Meta 文件、删除整个 `meta_config` 目录、删除非最后一个文件三类测试。
### 验收标准
- 复现“删除 Meta 配置后重载”操作时不再出现 `未加载到任何检索实体` 的失败日志或前端失败提示。
- 删除结果与实际文件状态一致；运行快照要么保留旧版本，要么按设计切换为空快照。
- `ConfigServiceImplTest`、`MetaDataServiceImplTest`、`ConfigControllerTest` 覆盖新增分支并通过。
- 删除非最后一个 Meta 文件、删除普通配置目录、递归删除等相邻场景不回归。
### 风险与待确认
- 类型：缺陷
- 领域：后端
- 优先级：中
- 待确认：产品是否允许平台在“没有任何检索实体”的状态下运行；若不允许，删除操作应被完整拒绝而不是先删后报错。
- 待确认：删除后是否允许回滚；若不允许，前端需要明确提示“已删除但 Schema 刷新失败”，并引导重新加载或恢复文件。
- 关联：`gitee#IKVC4O` 修复了目录递归删除参数，但未覆盖本 issue 的零实体场景。

## github#3 — 修复 DIH 等待补充信息提示被截断及转义换行失效
- 状态：open
- 标签：无
- 原始链接：https://github.com/coolxer-studio/zenvis/issues/3
- 作者：qihaha
- 更新时间：2026-11-03T05:55:08Z
### 需求摘要
DIH 智能体运行卡在等待用户补充信息时，提示正文被限制为 3 行，关键补充项不可见；部分模型输出的字面量换行符未转换为真实换行，导致多个参数挤成一段。现已改为完整展示 Markdown 提示并提供主动折叠，后端入库和前端展示均兼容转义换行；旧任务缺少完整交互记录时增加信息不完整提示。
前端单元测试 122 项通过；运行卡 Playwright E2E 11 项通过；后端 AgentRunServiceTest 通过；vue-tsc 与 ESLint 通过。
代码核对：当前 `main` 已包含对应实现。`agent-run-card.vue` 使用完整提示并提供“展开完整提示/收起提示”，`agent-run-message.ts` 将字面量 `\n`、`\r\n` 转为真实换行；`dih-agent-run-activity.spec.ts` 已覆盖完整展示和字面量换行两个场景。该修复早于 issue 创建时间，`github#2` 与 `github#3` 内容完全相同，判断为重复且已修复的追踪 issue。
### 修复范围
- 当前无需改代码。先在 `main` 上运行 `dih-agent-run-activity.spec.ts` 的相关用例和前端单元测试，确认无回归。
- 若仍可复现，再检查 `agent-run-card.vue` 的提示渲染和 `agent-run-message.ts` 的换行归一化是否被新入口绕过。
- 处理重复关系：保留一个追踪项或直接关闭两条 issue，不要分别实现两次。
### 验收标准
- 等待补充信息时完整展示 Markdown 提示，不出现静默 3 行截断。
- 模型输出中的字面量 `\n` 在界面显示为真实换行。
- 旧任务缺少完整交互记录时显示“信息可能不完整”提示。
- 相关 Playwright、前端单元测试、`AgentRunServiceTest`、`vue-tsc`、ESLint 通过。
### 风险与待确认
- 类型：缺陷
- 领域：前端
- 优先级：中
- 疑似重复：github#2
- 结论：已由提交 `fd4b090`（2026-10-31）修复，issue 在修复后创建且未带关闭 trailer，建议验证后关闭。
- 待确认：是否仍有个别旧会话或旧入口未经过新的换行归一化逻辑。

## github#2 — 修复 DIH 等待补充信息提示被截断及转义换行失效
- 状态：open
- 标签：无
- 原始链接：https://github.com/coolxer-studio/zenvis/issues/2
- 作者：coolxer-studio
- 更新时间：2026-11-03T05:52:37Z
### 需求摘要
DIH 智能体运行卡在等待用户补充信息时，提示正文被限制为 3 行，关键补充项不可见；部分模型输出的字面量换行符未转换为真实换行，导致多个参数挤成一段。现已改为完整展示 Markdown 提示并提供主动折叠，后端入库和前端展示均兼容转义换行；旧任务缺少完整交互记录时增加信息不完整提示。
前端单元测试 122 项通过；运行卡 Playwright E2E 11 项通过；后端 AgentRunServiceTest 通过；vue-tsc 与 ESLint 通过。
代码核对：当前 `main` 已包含对应实现，详见 `github#3` 的核对结论。`github#2` 与 `github#3` 为同一问题的重复 issue，均在修复提交 `fd4b090` 之后创建。
### 修复范围
- 当前无需改代码。运行 `dih-agent-run-activity.spec.ts` 中“完整展示 Markdown 提示”“字面量换行符”两个用例确认。
- 与 `github#3` 合并处理，关闭其中一条或两条都关闭，不重复实现。
### 验收标准
- 同 `github#3`：完整展示、真实换行、旧任务不完整提示均符合预期，相关测试通过。
### 风险与待确认
- 类型：缺陷
- 领域：前端
- 优先级：中
- 疑似重复：github#3
- 结论：已由提交 `fd4b090`（2026-10-31）修复，建议验证后关闭。

## github#1 — 数据大屏智能体使用的时候报错提示，当前工作流程阶段不允许执行
- 状态：open
- 标签：无
- 原始链接：https://github.com/coolxer-studio/zenvis/issues/1
- 作者：coolxer-studio
- 更新时间：2026-11-03T01:07:56Z
### 需求摘要
<img width="829" height="517" alt="Image" src="https://github.com/user-attachments/assets/5532c065-79a6-436a-abb5-141f34d28271" />
数据大屏智能体使用的时候报错提示，当前工作流程阶段不允许执行
代码核对：当前代码中最接近的报错是 `DashboardMcpTool.requireWorkflowStep` 和 `DataAppMcpTool.requireWorkflowStep` 抛出的“当前工作流阶段不允许此操作：<STEP>”。当模型调用的工具与当前 `DASHBOARD_*` 阶段不匹配时会触发，例如在 `DASHBOARD_DISCOVERY` 或 `DASHBOARD_PLAN_CONFIRMATION` 阶段直接调用 `visualization_dashboard_validate`，或在非 `DASHBOARD_APPLYING` 阶段调用 `visualization_dashboard_apply`。issue 截图和日志不足以判断具体工具与阶段。
### 修复范围
- 在 `DashboardMcpTool.requireWorkflowStep` 的异常中补充 `workflowId`、`agentType`、当前 `step` 和实际工具名，便于从用户日志定位。
- 检查 `DihChatApplicationService` 与 `VisualizationDashboardWorkflowDefinition` 的确认动作顺序：确认方案后必须先进入 `DASHBOARD_VALIDATING` 再允许 `validate`，发布确认后必须先进入 `DASHBOARD_APPLYING` 再允许 `apply`。
- 检查前端确认卡是否仍提供当前阶段不允许的动作，避免用户点击后触发后端拒绝。
- 如存在旧版本残留的 `AgentWorkflowState`，补充会话恢复或状态重置策略。
### 验收标准
- 按大屏智能体的发现、方案确认、校验、发布确认、发布完整链路操作时不再出现“当前工作流阶段不允许”错误。
- `visualization_dashboard_validate` 只在 `DASHBOARD_VALIDATING` 调用，`visualization_dashboard_apply` 只在 `DASHBOARD_APPLYING` 调用。
- 重复点击确认、刷新会话、恢复旧任务等场景下，阶段和动作保持一致。
- 补充大屏工作流顺序回归测试，并运行后端相关 Maven 测试。
### 风险与待确认
- 类型：缺陷
- 领域：前端
- 优先级：中
- 待补充：issue 截图中的实际工具名、当前阶段、操作序列和后端日志。
- 待确认：问题是否只出现在旧版本创建的大屏会话；若是，需明确是否做状态迁移。
- 风险：放宽阶段校验会削弱“先校验后发布”的一致性约束，不建议直接移除守卫。
