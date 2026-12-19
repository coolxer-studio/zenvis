# Gitee Issue 报告

- 生成时间：2026-12-13T20:28:43+08:00
- 范围：`gitee` 全部 open issue，已过滤 Pull Request。
- 数量：4

## gitee#IKVCV0 — zenvis作为mcp server的时候审批策略无法在通用agent中被提示，或出现mcp调用卡住的错误感官
- 状态：open
- 标签：无
- 原始链接：https://gitee.com/coolxer-studio/zenvis/issues/IKVCV0
- 作者：qihoho
- 更新时间：2026-11-15T07:13:56+08:00
### 需求摘要
zenvis作为mcp server的时候审批策略无法在通用agent中被提示，或出现mcp调用卡住的错误感官
代码核对：外部 Agent 通过 MCP 调用 ZenVis 时，`McpApprovalToolCallbackProvider.resolveContext` 会构造 `McpInvocationChannel.MCP_SERVER` 且没有本地用户/会话的上下文。`McpApprovalService.execute` 遇到 `ASK` 策略时仍会创建 `PendingApproval` 并等待 `app.ai.mcp.approval.timeout-seconds`（默认 300 秒）；但该通道没有可接收审批事件的前端，通用 Agent 也拿不到审批卡，因此调用会一直挂起直到超时。这是“无法提示”和“调用卡住”的直接根因。
### 修复范围
- 为 `MCP_SERVER` 通道定义独立审批契约：`ASK` 时立即返回结构化的 `approval_required`（包含 `requestId`、工具名、参数摘要和可用的审批入口），不要在当前 MCP 请求线程内阻塞等待。
- 保留 `ALLOW`/`DENY` 语义；不得因为外部客户端不支持审批而自动放行 `ASK` 工具。
- 审批完成后，允许外部 Agent 使用同一 `requestId` 重试；重试必须校验工具名、参数摘要和请求人/会话绑定。
- 在 `McpApprovalService` 增加 `MCP_SERVER + ASK`、`MCP_SERVER + ALLOW`、`MCP_SERVER + DENY`、审批后重试和超时分支测试。
### 验收标准
- 通用 Agent 调用需审批的 ZenVis MCP 工具时，立即收到明确的“需要审批”响应，不再卡住 300 秒。
- 审批完成后的重试可以正常执行；未审批、拒绝、超时均返回可识别状态。
- `ASK` 不会被静默降级为 `ALLOW`；`DENY` 仍然拒绝。
- `McpApprovalServiceTest`、`McpApprovalToolCallbackProviderTest` 覆盖上述通道并通过。
### 风险与待确认
- 类型：缺陷
- 领域：AI/DIH
- 优先级：中
- 待确认：通用 Agent 是否支持在工具响应中展示审批链接或轮询审批状态；若不支持，需要产品明确“先拒绝并提示到 ZenVis 审批中心处理”的交互。
- 风险：这是 MCP 对外契约变更，需要同步 `doc/08-API参考` 和插件/MCP 接入文档。
- 安全边界：不能为了规避卡住而自动批准 `ASK` 工具；审批必须绑定真实用户和会话。

## gitee#IKU9MD — 手动创建数据推送服务的时候不应该配置平台门禁限制
- 状态：open
- 标签：无
- 原始链接：https://gitee.com/coolxer-studio/zenvis/issues/IKU9MD
- 作者：coolxer-studio
- 更新时间：2026-11-10T14:06:16+08:00
### 需求摘要
手动创建数据推送服务的时候不应该提示：
配置未通过平台门禁：PUSH_META_REQUIRED  ClickHouse 写入必须绑定已发布 Meta 原文。；
修复建议：先调用 config_read 获取真实 Meta，再提交校验。 | PUSH_TESTS_REQUIRED  包含 Transform 或 ClickHouse 写入的配置必须提供单元测试。；修复建议：至少增加一个合法样例测试和一个异常/死信测试。
代码核对：当前 `main` 已由提交 `50accd6`（2026-11-10 20:55）修复，提交信息为“数据推送门禁仅作用于智能体入口”。该提交从 `PushTashServiceImpl.proxy` 移除了 `enforceProxyValidation`，手工页面/REST 创建或更新推送任务不再调用 `requireValidation`；智能体入口仍保留门禁。新增测试 `proxyForwardsWebPageCreationWithoutAgentGate` 和 `proxyForwardsRestUpdateWithoutAgentGate` 已验证转发时不再调用校验服务。该提交带有 `Gitee-Closes: #IKU9MD`，issue 仍未关闭，判断为关闭动作未执行。
### 修复范围
- 当前无需改代码。确认 `50accd6` 已存在于 Gitee `main` 后关闭 issue。
- 若仍能复现，检查手工创建入口是否误走了智能体 MCP 工具，或 Vectum 侧仍有独立门禁。
### 验收标准
- 手工页面和公开 REST 创建/更新推送任务时，不再因缺少候选摘要、Meta 原文或测试用例被平台门禁拒绝。
- 智能体入口仍执行 `PUSH_META_REQUIRED`、`PUSH_TESTS_REQUIRED` 等门禁。
- `PushTashServiceImplTest` 相关测试通过。
### 风险与待确认
- 类型：缺陷
- 领域：未分类
- 优先级：中
- 结论：已修复，建议验证后关闭。
- 待确认：手工入口放开后，是否需要在前端做非阻断提示，避免用户提交明显无效配置。

## gitee#IKSK5D — 测试 issue：验证 Gitee issue 工作流
- 状态：open
- 标签：无
- 原始链接：https://gitee.com/coolxer-studio/zenvis/issues/IKSK5D
- 作者：coolxer-studio
- 更新时间：2026-11-07T21:31:12+08:00
### 需求摘要
DIH 对话调用需要人工审批的 MCP 工具时，任务卡会显示等待审批，但审批卡未正常渲染，用户只能转到任务中心完成审批。定位为前端审批卡初始化顺序异常，以及同一 Run 追加消息后事件流未重新订阅；后端审批创建、持久化与执行链路正常。
已增加审批快照恢复和实时审批事件回归测试；前端单元测试 101 项、相关 Playwright 用例 9 项及 TypeScript 类型检查均通过。
代码核对：这是工作流验证用 issue，不是新的产品缺陷。当前 `dih-mcp-approval.spec.ts` 已覆盖 `WAITING_APPROVAL` 快照恢复和实时 `approval.required` 事件渲染，并验证“允许本次”提交 `approved`；`dih-agent-run-activity.spec.ts` 也覆盖等待补充信息和审批相关运行卡。issue 正文描述的修复和测试结果与当前代码一致。
### 修复范围
- 不修改产品代码。运行 `dih-mcp-approval.spec.ts` 和目标前端单元测试，确认审批卡快照恢复、实时事件、审批提交均通过。
- 若复现，再检查 `approval-message-part.vue` 初始化顺序和同一 Run 的事件流重新订阅逻辑。
- 验证完成后关闭该测试 issue。
### 验收标准
- 页面刷新或从快照恢复 `WAITING_APPROVAL` 时审批卡可见。
- 实时收到 `approval.required` 时审批卡可见，用户可允许或拒绝。
- 审批操作不会新增用户消息气泡，审批结果能回写任务。
- 相关 Playwright 和前端单元测试通过。
### 风险与待确认
- 类型：缺陷
- 领域：AI/DIH
- 优先级：中
- 结论：测试 issue，当前实现和回归测试已覆盖，建议验证后关闭。
- 待确认：是否还需要保留该 issue 作为 Gitee 工作流演练记录。

## gitee#IKSGM9 — 临时图表智能体会提示“查询方案未批准或本轮数据 MCP 未成功“
- 状态：open
- 标签：无
- 原始链接：https://gitee.com/coolxer-studio/zenvis/issues/IKSGM9
- 作者：coolxer-studio
- 更新时间：2026-11-03T09:10:40+08:00
### 需求摘要
为什么临时图表智能体会提示我“查询方案未批准或本轮数据 MCP 未成功，图表不能验证或入库。当前图表仍可加入图表库，但记录会保留未验证状态；如需重新查询，请调整查询方案或重试当前阶段。”
代码核对：当前代码把这段提示拆成了更细的校验码。`DihChatApplicationService.validateVisualizationChartArtifact` 在缺少 `planId` 时标记 `query_plan_missing`，在找不到已批准方案时标记 `query_plan_not_approved`，工具或参数不一致时分别标记 `query_tool_mismatch`、`query_parameter_mismatch` 等；前端 `visualization-preview-state.ts` 再根据校验码追加“仍可加入图表库但保留未验证状态”的说明。因此 issue 中的整句是旧的概括性提示，当前实现已经能区分具体原因。仍需确认这是预期的安全拦截，还是方案确认/`planId` 传递丢失导致的误判。
### 修复范围
- 先用问题会话复现，记录 `workflowId`、`planId`、`approvedPlanId`、已批准方案快照和实际拦截的 `validationCode`。
- 若是预期拦截：保留校验，优化文案，明确告诉用户缺少的是方案批准、工具匹配还是参数一致性，并给出下一步操作。
- 若是流程缺陷：修复方案确认结果的持久化或在图表生成阶段的 `planId` 传递，确保已批准方案能被 `approvedVisualizationPlan` 查到；不要移除校验。
- 补充后端测试覆盖“缺少 planId、方案未批准、方案已批准、工具不匹配、参数不匹配”，前端补充 `visualization-preview-state` 文案测试。
### 验收标准
- 已批准方案下临时图表可以完成验证和入库，不再误报“方案未批准”。
- 未批准或参数不一致时仍被拦截，并显示具体原因和可执行的下一步。
- 图表仍可加入图表库时，未验证状态标记保持正确。
- 相关后端 Maven 测试和前端单元测试通过。
### 风险与待确认
- 类型：缺陷
- 领域：AI/DIH
- 优先级：中
- 待补充：复现会话的 `planId`、审批记录和实际 `validationCode`。
- 待确认：用户期望的是“自动批准查询方案”还是“明确提示为什么未批准”；不能为了消除提示而绕过方案审批。
- 风险：移除或放宽图表验证会导致未验证数据进入图表库，需保持现有安全边界。
