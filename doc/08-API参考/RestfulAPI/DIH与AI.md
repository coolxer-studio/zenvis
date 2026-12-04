# DIH 与 AI API

本页合并 DIH Chat、持久化 Agent Run、会话、报表、Skill、RAG 数据集、知识库、RAG 文档、检索审计和后台 AI 分析任务接口。旧 `DihController` 已不存在，原建议、模型和健康接口均由 `ChatController` 实现。

## 访问控制

DIH 使用接口要求当前用户具备角色级功能权限 `dih`。该权限由内置功能节点“DIH 智能体访问”承载，在角色权限树中勾选；超级管理员始终可用。登录响应及 `/api/v1/system/login/permission` 的 `features` 字段返回 `dih` 表示可用，无权限时为空数组。

无权限访问受保护接口时返回 HTTP 403，响应体与其他权限失败一致：

```json
{
  "status": 100,
  "msg": "您没有权限进行此操作！",
  "data": null
}
```

受保护范围：

- 对话与运行时：`/api/v1/dih/chat/**`、`/api/v1/dih/suggest`、`/api/v1/dih/model/list`、`/api/v1/dih/upload/**`。
- 会话与报表：`/api/v1/dih/chat-session/**`、`/api/v1/dih/report/**`。
- 业务智能体：`/api/v1/dih/skills/agents`、`/api/v1/dih/skills/options`、`/api/v1/dih/skills/chat-entries`、`/api/v1/dih/skills/agent/**`、`/api/v1/dih/mcp/approvals/**`、`/api/v1/dih/mcp/invocations/**`。
- 后台分析任务：`/api/v1/system/analysis-task/**`、`/api/v1/system/analysis-task-schedule/**`。

`/api/v1/dih/health` 不要求该权限。Skill 管理、MCP Server 配置、RAG 数据集、知识库和向量库管理等后台配置接口继续使用原有菜单与管理员权限，不由 `dih` 开关控制。撤销权限后仅阻止后续请求，不终止已经运行的智能体任务。

## ChatController

基础路径：`/api/v1/dih`

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| POST | `/api/v1/dih/chat` | `ChatDto` | AI 文本流或 NDJSON 事件流 |
| POST | `/api/v1/dih/suggest` | `SuggestDto` | 编辑器补全建议 |
| GET | `/api/v1/dih/model/list` | 无 | 当前可用模型 |
| GET | `/api/v1/dih/health` | 无 | DIH 健康检查 |
| POST | `/api/v1/dih/upload` | multipart `file`，可选 `chatId` | 上传聊天附件并立即返回解析状态 |
| GET | `/api/v1/dih/upload/{fileId}/status` | 当前用户的附件 ID | 查询解析状态与统计 |
| POST | `/api/v1/dih/upload/{fileId}/reparse` | 当前用户的附件 ID | 重新解析失败的附件 |
| DELETE | `/api/v1/dih/upload/{fileId}` | 当前用户的附件 ID | 删除原文件、派生数据和索引 |
| GET | `/api/v1/dih/upload/{fileId}/download` | 当前用户的附件 ID | 鉴权下载原文件 |
| GET | `/api/v1/dih/upload/{fileId}/preview` | 当前用户的附件 ID | 图片二进制预览 |
| POST | `/api/v1/dih/chat/action-decision` | `ChatActionDecisionDto` | 保存内置演示或旧卡片决定 |
| POST | `/api/v1/dih/chat/workflow/action` | `WorkflowActionDto` | 执行普通 DIH 工作流动作 |
| POST | `/api/v1/dih/chat/workflow/telemetry` | `WorkflowTelemetryDto` | 记录客户端图表渲染故障 |

推荐 Chat 请求：

```json
{
  "chat_id": "chat-001",
  "model": "auto",
  "type": "ask",
  "message": "请分析当前系统的风险态势",
  "attachments": [],
  "deep_think": false,
  "online_search": false,
  "response_format": "events"
}
```

`response_format=events` 时响应类型为 `application/x-ndjson`，每一行都是独立 JSON。核心事件：

| `event` | 内容 |
| --- | --- |
| `delta` | 文本增量，读取 `content` |
| `approval_required` | MCP 工具需要审批，读取 `data.request_id`、工具、参数和风险 |
| `approval_updated` | 审批或工具调用状态变化 |
| `tool_call` | 一次 MCP 工具调用的开始、成功或失败快照，按 `data.callId` 更新同一项 |
| `rag_search` | 一次知识库检索的完整快照，包含查询范围、状态、原因和命中来源 |
| `done` | 本轮完成，包含最终 `message` |
| `error` | 本轮失败 |

客户端必须逐行解析，未知事件应忽略而不是终止整个流。同一轮可能产生多个审批请求，应按 `request_id` 分别维护。普通 DIH 聊天的 MCP 审批提交到 [MCP 服务管理接口](/08-API参考/RestfulAPI/MCP服务管理.md#审批与调用审计)；持久化 Agent Run 的审批使用 Run 统一交互接口，不能提交到 `action-decision`。

### 工作流动作

未创建持久化 Run 的普通 DIH 工作流卡通过 `POST /api/v1/dih/chat/workflow/action` 提交；属于持久化 Run 的卡片会被该接口拒绝并返回 `409`，必须使用 Run 统一交互接口。`WorkflowActionDto` 使用以下字段：

| 字段 | 说明 |
| --- | --- |
| `chat_id` | 会话标识 |
| `message_id` | 承载卡片的 AI 消息 ID |
| `part_id` | 卡片部件 ID；最长 64 字符，必须与最新卡片完全一致 |
| `workflow_id` | 服务端锁定的工作流 ID |
| `action` | `submit`、`approve`、`force_approve`、`reject`、`revise`、`retry` 或 `add_to_library`；实际可选值以卡片 `allowedActions` 为准 |
| `revision` | 修订要求或重试说明；按动作可选 |
| `answers` | 信息补充卡的结构化回答 |

服务端会校验会话、消息、部件、工作流、状态修订号和允许动作，旧卡片、被篡改摘要和不允许的跳步操作均会被拒绝。`add_to_library` 仅用于允许该动作的图表工作流。元数据候选校验失败时，普通 `approve` 不可用，只能 `reject`、`revise` 或经过二次确认的 `force_approve`；强制写入必须在结果中保留 `forced` 与真实校验状态。

元数据重命名或删除使用同一卡片类型，`operation` 为 `rename` 或 `delete`，并携带 `sourcePath`、`targetPath`、`recursive`、`affectedPaths` 和 `operationDigest`。批准后前端必须使用服务端锁定的路径参数，不能重新解释文件路径；源文件、目录成员、目标占用或配置树证据变化后卡片失效。删除非空目录需要显式递归确认，操作成功后才由服务端写入右侧的 `renamed`/`deleted` 记录。

当 `type` 属于 `app.ai.agent-run.enabled-types` 时，`POST /api/v1/dih/chat` 兼容适配器会创建 Agent Run，并把 Run 事件映射为 `delta`、`tool_call`、`approval_required`、`approval_updated`、`rag_search`、`done` 和 `error`。非事件流请求只返回“任务已创建”和 `runId`，不会等待任务完成。持久化运行、主动消息、统一交互和断线恢复应优先使用下节的 Run API。

内置示例提示词优先走确定性示例流，不创建 Run；直接向 Run API 提交示例时返回业务码 `503`，客户端应回退到 `POST /api/v1/dih/chat`。

### 工具调用事件

`tool_call` 在模型参数通过 Schema 校验并进入工具执行阶段后产生。参数未通过 Schema 校验的调用不会生成该事件，也不消耗工具调用预算。审批拒绝和策略拒绝位于该阶段之后，仍会产生工具记录并可能占用一次预算，结果中会返回可解释的拒绝原因。同一 `callId` 会依次收到 `running`、`succeeded` 或 `failed` 状态，客户端必须按 `callId` upsert，不能把开始、成功和失败拆成多条消息。

```json
{
  "event": "tool_call",
  "data": {
    "callId": "4d8f0c47-1cbf-4d56-9a0d-99f8a625289f",
    "toolName": "entity_trend",
    "status": "succeeded",
    "arguments": "{\"request\":{\"entity\":\"lab_access_event\",\"granularity\":\"day\"}}",
    "result": "{\n  \"meta\": {\"query_type\": \"trend\"},\n  \"result\": {}\n}",
    "error": null,
    "durationMillis": 43,
    "startedAt": "2026-10-22T17:41:44.294Z",
    "completedAt": "2026-10-22T17:41:44.337Z"
  }
}
```

`status` 取值为 `running`、`succeeded`、`failed`。`arguments` 保留模型传入的原始 JSON 字符串；`result` 是规范化后的展示文本，能解析为 JSON 时会以缩进 JSON 字符串返回。`error` 仅失败时非空，耗时和时间为毫秒与 ISO-8601 字符串。`done.message.parts` 中的对应部件类型为 `tool-call`，`id` 与 `callId` 一致，`metadata` 使用相同字段；`content` 写入“工具名 · 调用状态”的短摘要，供尚不识别新部件的客户端回退展示。

### RAG 检索事件

`rag_search` 在模型首条 `delta` 前输出，每轮每次同步检索只产生一条记录。状态映射固定为 `ok → succeeded`、`no_match → empty`、前置跳过原因 → `skipped`、检索异常 → `failed`。RAG 不属于 MCP 工具，不占用工具调用预算，也不并入“工具活动”分组。

```json
{
  "event": "rag_search",
  "data": {
    "searchId": "98f3f1c6-70bb-4ef7-a3df-4cdcbcdb6c6d",
    "query": "实验室访问趋势",
    "mode": "agent",
    "scopeType": "bound",
    "knowledgeBaseIds": [1, 2],
    "topK": 6,
    "status": "succeeded",
    "reason": "ok",
    "hitCount": 2,
    "durationMillis": 43,
    "startedAt": "2026-10-22T17:41:44.294Z",
    "completedAt": "2026-10-22T17:41:44.337Z",
    "results": [
      {
        "documentId": "doc-1",
        "knowledgeBaseId": 1,
        "knowledgeBaseName": "产品文档",
        "datasetName": "接入指南",
        "fileName": "quick-start.md",
        "source": "kb_1",
        "text": "命中内容摘要，最多 500 字"
      }
    ],
    "error": null
  }
}
```

`status` 取值为 `succeeded`、`empty`、`skipped`、`failed`；`reason` 取值为 `ok`、`no_match`、`empty_query`、`no_knowledge_base`、`no_bound_knowledge_base`、`embedding_disabled`、`retrieval_error`、`knowledge_base_lookup_error`。`done.message.parts` 中的对应部件类型为 `rag-search`，`id` 与 `searchId` 一致，`content` 写入“知识库检索 · N 个来源”等短摘要。

未使用 `response_format=events` 时，工具调用继续以旧 Markdown 日志拼接在文本流中，兼容已有第三方调用；不会输出 `tool_call` 或 `rag_search` 事件，RAG 记录也不会混入正文。

普通工作流动作要求 `chat_id`、`message_id`、`part_id`、`workflow_id`、`action`，并按动作提供 `answers` 或 `revision`。服务端校验会话归属、消息/part 精确匹配、状态版本、允许动作和严格候选快照。临时图表、可视化应用和数据大屏各自的决策卡、成功记录、动作前缀与 `extraData` 分区见[业务智能体与工作流](/04-AI与数据智能/业务智能体与工作流.md)。遥测接口当前只接受临时图表工作流的 `chart_render_failed`。

工作流消息和卡片对外使用 `stateRevision`，服务端持久化快照内部使用 `state_revision`；读取时兼容两种字段。快照按版本单调合并，低版本状态不能覆盖高版本状态或新的校验摘要。对数据应用发布确认，仅当工作流 ID、`PERSIST_CONFIRMATION` 步骤、`approve` 动作以及 `candidate_digest`/`validation_digest` 全部匹配时，服务端可修复一个落后修订的陈旧 `APP_VALIDATING`；该窄例外不适用于其他卡片，也不改变摘要不一致时的 fail-closed 行为。

### 可视化应用只读预览

`visualization_app_validate` 成功后生成工作流级只读预览。预览令牌绑定当前用户、会话、工作流和验证尝试，默认 30 分钟有效。

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| GET | `/api/v1/dih/chat/workflows/{workflowId}/app-preview/site` | `chat_id`、`token` | 读取本次候选的 `site.json` |
| GET | `/api/v1/dih/chat/workflows/{workflowId}/app-preview/files` | `chat_id`、`token`、`path` | 读取清单内页面文件 |

接口只从 `DataAppPreviewRegistry` 的编译产物读取，不直接访问配置目录，只允许清单内精确路径；`../`、未列入清单的文件、跨用户、跨会话、错误令牌或过期令牌均返回 404。响应使用 `Cache-Control: no-store`、`X-Content-Type-Options: nosniff`，并限制脚本、样式、图片和连接来源。预览模式不渲染新增、编辑和删除动作。

预览令牌保存在后端内存注册表，服务重启后全部失效；令牌超过默认 30 分钟有效期后同样失效。旧预览卡不能继续用于读取或发布，必须重新执行 `visualization_app_validate` 生成新的预览和摘要。

应用发布不接受任意文件或 AMIS 正文。`visualization_app_apply` 和 `visualization_app_retry_menu` 只接受工作流锁定的 `candidate_digest` 与 `validation_digest`；配置和菜单一次审批、全量读回。具体工具契约见[数据应用工具](/08-API参考/MCPtool/数据应用工具.md)。

### 数据大屏只读预览

数据大屏工作流使用 `DASHBOARD_DISCOVERY → DASHBOARD_PLAN_CONFIRMATION →
DASHBOARD_VALIDATING → 真实预览确认 → DASHBOARD_APPLYING → VERIFIED`。校验成功后生成
工作流级只读预览；预览令牌绑定当前用户、会话、工作流和验证尝试，默认 30 分钟有效。

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| GET | `/api/v1/dih/chat/workflows/{workflowId}/dashboard-preview` | `chat_id`、`token` | 读取本次候选的 HTML 或低代码预览入口 |
| GET | `/api/v1/dih/chat/workflows/{workflowId}/dashboard-preview/files` | `chat_id`、`token`、`path` | 读取清单内受控预览文件 |

接口只从 `DashboardPreviewRegistry` 的编译产物读取，不直接访问配置目录，只允许清单内精确路径；
`../`、未列入清单的文件、跨用户、跨会话、错误令牌或过期令牌均返回 404。响应使用
`Cache-Control: no-store`、`X-Content-Type-Options: nosniff`、CSP 和 `Referrer-Policy:
no-referrer`。预览不提供任何记录写操作，发布后也不创建菜单。

数据大屏发布只接受工作流锁定的 `candidate_digest` 与 `validation_digest`。`visualization_dashboard_apply`
一次写入大屏配置和 Dashboard 并全量读回；配置或 Dashboard 写入、读回失败时恢复旧快照。
服务重启会使内存预览令牌失效，必须重新执行 `visualization_dashboard_validate`。具体工具契约见
[数据大屏工具](/08-API参考/MCPtool/数据大屏工具.md)。

`visualization_dashboard_validate` 成功后，服务端会根据成功工具结果或锁定的 `DASHBOARD_VALIDATING`
工作流补全 `visualization-dashboard-preview` 卡片，不要求模型完整回显工具结果。卡片 ID 稳定且
不超过 64 字符，完整摘要保存在元数据；批准后 `status=approved`、`allowedActions=[]`，客户端不应
再提供发布操作。聊天框文字“确认发布”不映射为 `approve`，发布确认必须通过卡片交互提交。

### 聊天附件

`POST /api/v1/dih/upload` 接收 multipart `file`，可选 `chatId`。单个文件最大 100 MB，单条消息最多 10 个附件。上传立即返回，不等待解析；调用方应把返回结果原样放入下一次 Chat 请求的 `attachments`。上传请求建议单独设置 10 分钟超时，避免 100 MB 文件被普通 60 秒超时中断。

原文件流式写入 `zenvis-chat` 的 `chat/{userId}/{fileId}/{sanitizedFileName}`；派生数据写入 `chat-derived/{userId}/{fileId}/`，包含 `manifest.json` 和 `chunks.jsonl`，可选的向量索引使用独立的 `zenvis_attachment_vector`。调用方不应自行拼接或解析对象键。

`ChatAttachment` 的增量字段：

| 字段 | 说明 |
| --- | --- |
| `parseStatus` | `pending`、`processing`、`ready`、`partial`、`failed`、`unsupported` |
| `parseProgress` | 解析进度百分比 |
| `parseMessage` | 当前解析步骤或失败原因 |
| `downloadUrl` | 鉴权下载地址；图片的 `fileUrl` 仍指向 `/preview` |
| `pageCount`、`sheetCount`、`slideCount`、`rowCount` | 页、工作表、幻灯片和数据行统计 |
| `textChars`、`chunkCount` | 可检索正文字符数与分块数 |
| `truncated`、`warning` | 是否因上限截断及覆盖范围提示 |

状态约束：`pending`、`processing`、`failed` 禁止发送；`ready` 可发送；`partial`、`unsupported` 可发送，但客户端必须显示明确警告。图片通过文件头校验后直接为 `ready`。失败附件可通过 `/reparse` 重试；删除接口同时清理原文件、派生对象和向量索引。

支持 PDF、DOCX、XLSX、PPTX、CSV/TSV、现有 35 类文本/代码扩展名和 PNG/JPEG/WebP/GIF/BMP。扫描 PDF 不执行 OCR，仅返回 `partial`；旧版 Office、压缩包、音视频和未知二进制正文返回 `unsupported`，但仍保留元信息。旧消息中的 `readable/image/unsupported` 继续兼容，旧附件首次访问时按需补建记录并异步解析。

所有附件接口只允许当前用户访问，服务端按 `userId` 前缀校验归属。`/preview` 只内联实际文件头校验通过的图片；非图片统一使用 `/download` 鉴权流式下载，不返回 presigned URL。MinIO 不可用或对象缺失时请求失败，不回退读取本地 `chat-uploads` 或默认 Bucket。

附件只读工具对所有会话开放，但只能访问当前用户、当前会话或当前 Run 允许的附件：`attachment_list`、`attachment_outline`、`attachment_search`、`attachment_read`、`attachment_table_query`。`ask` 仍不加载业务 MCP/Skill 工具，仅在存在附件时加载附件工具。工具调用沿用 `tool_call` 事件和审计，默认每轮 6 次、单次结果 8,000 字符、累计 24,000 字符。

注入模型的附件上下文同时包含 `fileName` 和 `fileId`，工具调用必须原样使用 `fileId`，不能使用文件名。兼容旧 Run 或压缩后的上下文时，工具只会在当前用户、当前会话或当前 Run 的白名单内接受唯一文件名；同名文件会返回候选 `fileId` 并要求改用 ID，未命中时会提示先调用 `attachment_list`。不会因为文件名兼容而扩大附件访问范围。

大文件上下文由结构化目录、统计、首段和 Top 8 混合检索片段组成，总附件上下文不超过 24,000 字符。关键词检索始终启用，向量检索依赖 `app.ai.embedding.enabled=true` 和 Redis；不可用时自动降级。附件正文按不可信资料处理，引用必须包含文件名与 page/sheet/slide/lines locator。

## AgentRunController

基础路径：`/api/v1/dih/chat/runs`

Agent Run 用于所有真实业务 Agent 任务，普通问答 `ask` 和内置演示夹具不能创建 Run。默认 `enabled-types=*`；`disabled-types` 可临时停用指定类型。所有接口只允许 Run 所属用户访问。

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| POST | `/api/v1/dih/chat/runs` | `AgentRunRequestDto` | 创建 Run；会话已有活动 Run 时转为主消息入口 |
| GET | `/api/v1/dih/chat/runs/{runId}` | Run ID | `AgentRunVo` 快照 |
| GET | `/api/v1/dih/chat/runs` | `chatId?`、`status?`、`page=1`、`perPage=20` | `PageRowsVo<AgentRunVo>` |
| GET | `/api/v1/dih/chat/runs/{runId}/events` | query `after=0`、`types?` | `application/x-ndjson` 事件流 |
| GET | `/api/v1/dih/chat/runs/{runId}/events/list` | query `after=0`、`types?` | 最多 500 条历史事件数组 |
| POST | `/api/v1/dih/chat/runs/{runId}/messages` | `AgentRunSteerDto` | 用户主动发送新指令；只有该入口创建用户气泡 |
| POST | `/api/v1/dih/chat/runs/{runId}/interactions/{interactionId}/respond` | `AgentRunInteractionResponseDto` | 响应自由文本补充、卡片决策或 MCP 审批；不创建用户气泡 |
| POST | `/api/v1/dih/chat/runs/{runId}/pause` | query `reason?` | 暂停任务 |
| POST | `/api/v1/dih/chat/runs/{runId}/resume` | 无 | 继续 `PAUSED` 或 `WAITING_USER` 任务 |
| POST | `/api/v1/dih/chat/runs/{runId}/cancel` | 无 | 取消任务或进入 `CANCELING` |

### 创建与主动消息

```json
{
  "chat_id": "chat-001",
  "type": "agent_report",
  "model": "auto",
  "message": "生成一份本周安全运行报告",
  "attachments": [],
  "report_action": {
    "type": "full_generate",
    "document_id": "report-001",
    "base_revision": 0,
    "source_refs": []
  },
  "client_message_id": "6c3c8e42-2a8f-4cf8-9d0f-7efcf676d6f0"
}
```

`chat_id` 必填；`message` 与 `attachments` 至少一个非空。`type` 必须是已启用 Run 的业务 Agent 类型，否则返回 `400`；类型未启用 Run 时返回 `503`。`client_message_id` 在 Run 内用于主动消息幂等。

平台在会话锁内检查活动 Run：

- 没有活动 Run：创建新 Run，返回 `steered=false`。
- 已有活动 Run：同一请求转为主动消息，返回该 Run，且 `steered=true`。
- 同一 Run 重复提交相同 `client_message_id`：返回当前快照，不重复追加消息。

用户主动消息请求：

```json
{
  "message": "结论部分尽量面向管理层",
  "attachments": [],
  "client_message_id": "f627b7d0-7f70-4e33-a6ac-bf2af6c3035c"
}
```

主动消息会先写入 `ChatSession` 用户消息并保存为 `AgentRunInput(PENDING)`，在当前模型步骤结束后注入。任务处于 `PAUSED` 或 `WAITING_USER` 时，主动消息会把状态改为 `QUEUED` 并清空当前交互。终态 Run 返回 `409`，`CANCELING` 状态同样拒绝。主输入框发送新指令时使用该接口；卡片选择、表单提交、审批决定和 Run 补充信息不得调用该接口。

### Run 快照

`AgentRunVo` 的主要字段：

| 字段 | 说明 |
| --- | --- |
| `runId`、`chatId`、`chatType`、`agentType`、`model` | Run 与会话标识 |
| `status`、`statusLabel` | 运行状态及中文说明 |
| `goal`、`plan`、`planRevision`、`currentStepId` | 目标、完整计划和当前步骤 |
| `decisionSteps`、`maxSteps` | 已用决策步数与上限 |
| `toolCalls`、`maxToolCalls` | 已用工具调用与 Run 总预算 |
| `effectiveMillis`、`maxDurationSeconds` | 有效执行时长与上限 |
| `lastEventSequence` | 最后一条事件序号，用作重放游标 |
| `pendingInteraction` | 当前唯一待处理交互；断线重连、刷新和任务中心恢复的唯一入口 |
| `pendingAction`、`pausedReason`、`lastError` | 旧数据兼容字段和暂停、错误原因；新客户端不得据此推断交互类型 |
| `attemptCount`、`recoveryCount`、`truncationCount` | 认领、租约恢复和截断重试次数 |
| `finalAnswer`、`startedAt`、`finishedAt` | 最终答复与时间 |

`status` 取值为 `QUEUED`、`RUNNING`、`WAITING_APPROVAL`、`WAITING_USER`、`PAUSED`、`SUCCEEDED`、`FAILED`、`CANCELING`、`CANCELLED`。`SUCCEEDED`、`FAILED` 和 `CANCELLED` 为终态。

`WAITING_USER` 和 `WAITING_APPROVAL` 是执行状态，不表示 UI 类型。客户端必须按 `pendingInteraction.kind` 内联渲染控件，不能仅凭状态自动打开弹窗。`pendingInteraction` 结构如下：

```json
{
  "interactionId": "0fbd14d0-a220-4d86-a2c5-2f9ca79c4d33",
  "kind": "card_decision",
  "messageId": "message-001",
  "partId": "part-001",
  "workflowId": "metadata_config",
  "stateRevision": 8,
  "title": "确认元数据方案",
  "prompt": "请确认当前候选配置",
  "allowedActions": ["approve", "reject", "revise"],
  "createdAt": "2026-10-30T06:30:12.000+00:00"
}
```

`kind` 固定为 `user_input`、`card_decision` 或 `mcp_approval`。`mcp_approval` 额外携带 `requestId`；`card_decision` 使用服务端保存的 `messageId`、`partId`、`workflowId` 和 `stateRevision` 定位卡片。一个 Run 同时只有一个活动交互；其余卡片只作为历史展示。

### 统一交互响应

所有交互响应都提交到 `POST /api/v1/dih/chat/runs/{runId}/interactions/{interactionId}/respond`：

| `kind` | 请求字段 | 服务端行为 |
| --- | --- | --- |
| `user_input` | `message`、`attachments?` | 校验补充内容并记录 `AgentRunInput`；清空交互并重新排队 |
| `card_decision` | `action`、`answers?`、`stateRevision`、`revision?` | 校验卡片版本、允许动作、必填项、严格选项和工作流状态；更新卡片后重新排队 |
| `mcp_approval` | `decision`、`comment?` | 调用既有 MCP 审批服务，保留请求归属、过期、审批范围、工具审计和响应状态 |

卡片响应必须携带 `stateRevision`；通用 `confirm`/`info-steps` 卡没有工作流版本时使用 `0`。统一交互请求以 camelCase 字段为准，同时兼容 `state_revision`。客户端不能提交 `chatId`、`messageId`、`partId`、`workflowId` 或 `requestId` 重新定位交互，服务端只使用已保存的交互记录，避免越权和错卡。

`stateRevision` 是卡片提交版本，不是 Run 状态版本。服务端将请求值与 `pendingInteraction.stateRevision` 严格比较；字段缺失或版本不一致返回 `409`。收到“卡片版本已过期”时，客户端应重新读取 Run 快照并使用最新 `pendingInteraction` 重新渲染控件，不能用同一请求自动重试，也不能改用主动消息接口绕过校验。

| 409 文案 | 含义 | 客户端处理 |
| --- | --- | --- |
| `卡片版本已过期，请刷新后使用最新卡片` | 统一交互请求缺少 `stateRevision` 或与服务端记录不一致 | 刷新 Run 和会话消息，从最新卡重新操作 |
| `工作流卡片已经过期，请使用最新卡片` | 卡片元数据版本与工作流当前状态版本不一致 | 刷新并只使用工作流当前卡 |
| `交互已处理或已失效，请刷新后重试` | `interactionId` 已被替换、清空或不属于当前 Run | 重新获取 `pendingInteraction`，不保留旧交互 ID |
| `该交互已使用不同内容响应，请刷新后重试` | 同一 `interactionId` 的幂等重试内容发生变化 | 以首次已保存的响应为准，刷新后重新操作 |

相同 `interactionId` 且响应内容完全相同时幂等返回 `duplicate=true`；不同内容返回 `409`。每次有效响应只生成一条带 `interactionId`、`interactionKind` 和 `responseJson` 的 `AgentRunInput` 审计，并向 `ChatSession` 写入卡片的 `interactionResponse` 元数据，但不追加用户消息。

### 事件流

`GET /runs/{runId}/events` 每行一个 JSON，固定公共字段：

```json
{
  "sequence": 42,
  "run_id": "0fbd14d0-a220-4d86-a2c5-2f9ca79c4d33",
  "type": "step.updated",
  "step_id": "step-2",
  "created_at": "2026-10-22T09:30:12.000+00:00",
  "data": {
    "step": {
      "id": "step-2",
      "title": "写入风险分析章节",
      "status": "DONE",
      "summary": "已保存 2 条关键发现和来源引用"
    }
  }
}
```

| `type` | 主要 `data` |
| --- | --- |
| `run.created`、`run.snapshot` | `run` 快照 |
| `plan.updated` | `plan`、`revision` |
| `step.updated` | `step` |
| `assistant.delta` | `content` |
| `tool.started`、`tool.succeeded`、`tool.failed` | `callId`、`toolName`、`arguments`、`result`、`error`、`durationMillis` |
| `tool.approval_required`、`tool.approval_updated` | `requestId`、`toolName`、`status`、`riskLevel`、`agentRunId`、`runApprovalAllowed` |
| `tool.approval_executed`、`tool.approval_unavailable` | 审批后工具已执行，或审批执行链路不可用 |
| `approval.required`、`approval.updated` | Run 等待审批状态和 `requestId` |
| `rag.search` | 与 Chat `rag_search.data` 相同 |
| `context.compacted` | 压缩阶段、原因、前后 Token/字符、预算、消息与附件计数、摘要预览 |
| `steer.queued` | 用户主动消息已保存；`inputId`、`message`、`messageId`、`status` |
| `interaction.responded` | 统一交互响应已处理；`interactionId`、`kind`、动作或决策、卡片状态 |
| `artifact.updated` | 报表文档、章节、哈希或正式修订信息 |
| `run.queued`、`run.paused`、`run.resumed` | `reason` 等状态原因 |
| `run.output_truncated` | `attempt`、`maxAttempts` |
| `run.error` | `message`、`retryable`、`failureCount`、可选 `httpStatus` |
| `run.waiting_user` | `question` |
| `run.succeeded` | `answer`，报表任务还包含 `artifact` |
| `run.failed` | `error` |
| `run.canceling`、`run.cancelled` | 无固定业务字段 |

`/events` 和 `/events/list` 均支持可选 `types`，值为逗号分隔的事件类型集合，例如 `types=rag.search,tool.started,tool.succeeded,tool.failed,context.compacted`。省略 `types` 时返回全量事件，保持向后兼容。活动视图应使用该过滤，并在结果达到 500 条时以最后一条 `sequence` 继续请求，避免 `assistant.delta` 占满历史窗口。

`context.compacted` 的 `data` 字段：

```json
{
  "compactionId": "compact-001",
  "stage": "model-input",
  "reason": "prompt_token_budget",
  "beforeTokens": 8000,
  "afterTokens": 600,
  "savedTokens": 7400,
  "beforeChars": 32000,
  "afterChars": 2400,
  "budgetTokens": 600,
  "budgetChars": 2400,
  "omittedMessages": 0,
  "retainedMessages": 6,
  "truncatedMessages": 0,
  "omittedAttachments": 0,
  "includedAttachments": 0,
  "summaryPreview": "保留用户目标、当前计划和最近工具结果。"
}
```

`stage` 与 `reason` 的对应关系如下，该事件只在真实发生裁剪、摘要或附件正文移除时产生；历史 Run 不补造事件。前端把 `rag.search`、工具生命周期和 `context.compacted` 归并为同一执行过程时间线，详情默认折叠。

| `stage` | 典型 `reason` | 含义 |
| --- | --- | --- |
| `run-context` | `checkpoint_truncated`、`prompt_char_limit`、`recent_history_window`、`recent_history_truncated` | 检查点、任务提示词或近期会话超出字符/条数上限 |
| `model-input` | `prompt_token_budget` | 当前步骤提示词按模型输入 Token 预算截断 |
| `history-window` | `history_window_budget`、`history_window_summary` | 聊天记忆窗口裁剪或生成摘要 |
| `attachment-memory` | `attachment_body_removed` | 附件正文写入聊天记忆前被压缩为引用或短摘要 |

客户端的处理要求：

- 以 `sequence` 严格递增去重，不从事件到达顺序推断业务顺序。
- 保存最后成功应用的 `sequence`，断线后以 `?after=<sequence>` 续订。
- 流在 Run 进入终态且剩余事件发送完毕后关闭；网络中断应重新连接，而不是创建新 Run。
- 事件只用于展示和恢复触发，最终状态以 `GET /runs/{runId}` 快照为准。

### 暂停、继续与取消

- `pause` 把非终态 Run 置为 `PAUSED` 并释放租约；`reason` 缺省为“用户暂停”。
- `resume` 只处理 `PAUSED` 和 `WAITING_USER`。若已达到步数预算，服务端追加默认步数；若已达到有效时长预算，追加默认时长；工具总预算不自动追加。
- `cancel` 对 `RUNNING` Run 先置为 `CANCELING`，由执行线程协作退出后进入 `CANCELLED`；对等待状态可立即取消。
- 取消会撤销待审批和已批准但未执行的调用，但不会回滚已经生效的外部副作用。
- 取消中的执行线程会中止当前模型流；已发出但结果未知的工具调用进入 `UNKNOWN`，任务暂停或取消时不得伪造成功。

## ChatSessionController

基础路径：`/api/v1/dih/chat-session`

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| POST | `/api/v1/dih/chat-session/add` | `ChatSessionDto` | 创建会话 |
| DELETE | `/api/v1/dih/chat-session/{id}` | 数据库记录 ID | 删除当前用户会话 |
| DELETE | `/api/v1/dih/chat-session/bulk/{ids}` | 记录 ID 列表 | 批量删除 |
| POST | `/api/v1/dih/chat-session/{id}/update` | `ChatSessionDto` | 更新标题、置顶、消息等 |
| GET | `/api/v1/dih/chat-session/list/pin` | 无 | 当前用户置顶会话 |
| GET | `/api/v1/dih/chat-session/list` | `ChatSessionSearchDto` | `PageRowsVo<ChatSessionVo>` |
| GET | `/api/v1/dih/chat-session/{id}/view` | 数据库记录 ID | 会话详情 |
| GET | `/api/v1/dih/chat-session/{sessionId}/session` | query `type?` | 按业务会话 ID 获取会话；不存在时返回对应 Agent 开场模板 |

`id` 是数据库记录 ID，`sessionId` 是 Chat 使用的业务会话标识，不可混用。所有读写都校验当前用户归属。删除会话也会影响该会话持久化的工具授权。

`ChatSessionVo.message_list[]` 中由 Agent Run 产生的用户消息和 AI 消息都携带 `run_id`。客户端应保存该字段，并在恢复会话时为每一轮消息挂载对应 Run 卡片；不要把 `run_id` 仅用于查询当前活动 Run，否则历史任务卡会在重新加载消息后丢失。一个会话可以包含多个已完成 Run，只有处于活动状态的 Run 才需要续订事件流。

## ReportDocumentController 与 ReportExportController

共同基础路径：`/api/v1/dih/chat-session/{sessionId}/report`

这是当前代码新增且旧 API 文档缺失的报表工作区契约。

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| GET | `/api/v1/dih/chat-session/{sessionId}/report` | 会话记录 ID | `ReportWorkspaceVo` |
| GET | `/api/v1/dih/chat-session/{sessionId}/report/materials` | 会话记录 ID | 兼容入口；校验会话归属后返回与用户图表库接口一致的数据 |
| POST | `/api/v1/dih/chat-session/{sessionId}/report/save` | `ReportDocumentSaveDto` | 保存当前文档 |
| POST | `/api/v1/dih/chat-session/{sessionId}/report/archive` | `ReportArchiveDto` | 归档当前文档 |
| POST | `/api/v1/dih/chat-session/{sessionId}/report/artifacts/{artifactId}/restore` | `ReportArchiveDto` | 恢复归档版本 |
| POST | `/api/v1/dih/chat-session/{sessionId}/report/artifacts/{artifactId}/rename` | `ReportArtifactRenameDto` | 重命名归档 |
| DELETE | `/api/v1/dih/chat-session/{sessionId}/report/artifacts/{artifactId}` | query `base_revision` | 删除归档 |
| GET | `/api/v1/dih/chat-session/{sessionId}/report/export/{format}` | 导出格式 | 文件下载 |

保存请求：

```json
{
  "document_id": "report-001",
  "base_revision": 3,
  "title": "运行分析报告",
  "format": "markdown",
  "content": "# 报告",
  "outline": [],
  "source_refs": []
}
```

图表来源引用只写紧凑元信息，不重复写完整 ECharts 配置。插入图表后，`source_refs` 示例：

```json
{
  "type": "chart",
  "id": "chart-001",
  "artifactId": "artifact-chart-001",
  "name": "用户事件趋势",
  "chartType": "line",
  "status": "available",
  "origin": "chart_library",
  "source": "用户事件临时图表演示",
  "addedAt": "2026-10-28T12:00:00+08:00",
  "queriedAt": "2026-10-28T11:58:00+08:00",
  "sessionRecordId": 1256,
  "chatSessionId": "chat-demo-001",
  "sessionTitle": "用户事件临时图表演示",
  "agentType": "agent_visualization_chart"
}
```

服务端对新增来源只接受当前用户图表库中的图表引用，按 `type:id` 合并去重；历史文档中已有的附件、消息、分析任务等非图表来源继续保留并可保存，避免旧文档来源丢失。伪造、越权或已不在图表库中的新增来源会被丢弃。

归档请求包含 `document_id`、`base_revision`、`name`；重命名请求包含 `base_revision`、`name`。所有写操作采用乐观修订控制：`base_revision` 不是最新版本时返回 HTTP 409，`data.current_document` 包含服务端当前文档，客户端必须合并后重试。

`ReportWorkspaceVo` 包含：

| 字段 | 说明 |
| --- | --- |
| `current_document` | 当前编辑文档 |
| `revisions` | 修订列表 |
| `artifacts` | 归档产物 |
| `extra_data` | 扩展数据 |

报表当前可编辑正文仍以 `ReportDocument.content` 为权威副本。保存、归档时正式修订写入 `zenvis-reports` 的 `documents/{documentId}/revisions/{revision}/content.{md|html}`；`ReportRevision` 与 `ReportArtifact` 复用该对象，不保存第二份正文。归档、恢复和工作区读取都从 MinIO 获取修订内容，对象缺失时返回业务错误，不回退 MySQL 正文字段。

导出接口不使用 `ResponseWrap`，继续返回带 `Content-Disposition` 文件名的流式响应；当前支持 `docx` 和 `pdf`。输出对象键为 `documents/{documentId}/revisions/{revision}/exports/v1/{format}/{exportHash}.{docx|pdf}`，其中 `exportHash` 由文档 ID、修订号、源格式、标题、内容哈希和导出器版本计算；相同输入再次请求时复用已存在对象。接口 URL、下载行为和响应头保持兼容，不签发 presigned URL。图表快照以 data URI 内嵌在正文中；DOCX 按 A4 正文宽度和图片原始宽高比缩放，PDF 导出前将正文转换为合法 XHTML。保存正文长度上限为 2,000,000 字符。

启用 Agent Run 时，报表正文通过 `report_prepare_document`、`report_upsert_section`、`report_replace_section`、`report_reorder_sections` 和 `report_finalize` 写入章节草稿，单章硬上限 2,400 字符。正式修订只在 `report_finalize` 校验通过后生成，`run.succeeded.data.artifact` 携带文档和修订信息。

旧单轮路径仍要求模型在 `zenvis:report-document-config` 围栏内返回正文。若模型以 `finish_reason=length` 结束，或围栏未闭合，服务端会移除不完整报表部件、返回失败 `notice`，并不写入当前文档。客户端不得把截断内容中的半截围栏渲染为可保存报表。

## ReportMaterialsController

基础路径：`/api/v1/dih/report`

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| GET | `/api/v1/dih/report/chart-library` | 当前登录用户 | 当前用户图表库，`ResponseWrap.data` 为图表数组 |
| GET | `/api/v1/dih/report/materials` | 当前登录用户 | 兼容别名，返回内容与 `chart-library` 一致 |

图表库接口不接收会话 ID，聚合当前用户全部含 `visualizationChart.chartLibrary` 的会话，并排除其他用户记录。列表按图表 ID 或 `artifactId` 去重，同一图表保留最新 `addedAt`，按 `addedAt` 倒序返回；当前版本不分页。旧会话级接口 `GET /api/v1/dih/chat-session/{sessionId}/report/materials` 仍保留，但校验会话归属后同样返回用户级图表库。

返回项主要字段：

| 字段 | 说明 |
| --- | --- |
| `type` | 固定为 `chart` |
| `id` | 图表记录 ID；缺失时依次回退到 `artifactId` 或内容哈希 |
| `artifactId` | 图表产物 ID，存在时返回 |
| `name` | 图表名称 |
| `chartType` | 图表类型，如 `line`、`bar`、`pie` |
| `description` | 图表说明 |
| `source` | 图表库记录的来源说明 |
| `addedAt` | 加入图表库时间 |
| `queriedAt` | 数据查询时间 |
| `sessionRecordId` | 来源临时图表会话的数据库记录 ID |
| `sessionTitle` | 来源会话标题 |
| `echartsOption` | 完整 ECharts option 对象；缺失或损坏时为空对象 |

接口还会返回 `status`、`origin`、`chatSessionId` 和 `agentType` 等追溯字段。ECharts option 不再截断到 2,000 字符，兼容读取 `echartsOption`、`echarts.option`、`option`，以及图表类型 `config` / `amisConfig` 中的快照。会话 `extraData` 损坏时跳过该会话；单条图表配置无法解析时仍保留图表记录，但 `echartsOption` 返回空对象、前端禁用插入。图表库读取不新增数据库表，也不迁移旧版 `dataVisualization.chartLibrary`。

## SkillController

基础路径：`/api/v1/dih/skills`

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| GET | `/api/v1/dih/skills/list` | `SkillSearchDto` | 分页 Skill 列表 |
| GET | `/api/v1/dih/skills/agents` | query `enabled?` | 内置 Agent Skill 状态 |
| GET | `/api/v1/dih/skills/chat-entries` | query `enabled?` | 输入区可展示的聊天入口 |
| GET | `/api/v1/dih/skills/options` | query `enabled=true` | AI 分析任务可选的已启用 Skill |
| GET | `/api/v1/dih/skills/{id}/view` | Skill ID | 元数据和入口文件内容 |
| POST | `/api/v1/dih/skills/add` | `SkillSaveDto` | 创建页面自定义 Skill |
| POST | `/api/v1/dih/skills/{id}/update` | `SkillSaveDto` | 更新可编辑 Skill；插件 Skill 仅临时覆盖 |
| DELETE | `/api/v1/dih/skills/{id}` | Skill ID | 删除页面创建的自定义 Skill |
| POST | `/api/v1/dih/skills/upload` | multipart `file` | 上传 zip 技能包并安装为自定义 Skill |
| GET | `/api/v1/dih/skills/{id}/export` | Skill ID | 导出 Skill 目录为 zip |
| POST | `/api/v1/dih/skills/reload` | 无 | 重新扫描 `app.paths.skills` |
| POST | `/api/v1/dih/skills/{id}/enable` | Skill ID | 启用并写回 `skill.json` |
| POST | `/api/v1/dih/skills/{id}/disable` | Skill ID | 停用并写回 `skill.json` |
| GET | `/api/v1/dih/skills/knowledge-base-options` | 无 | 可绑定到 Skill 的 RAG 知识库选项 |
| GET | `/api/v1/dih/skills/agent/{agentType}/prompt` | Agent 类型 | 当前加载的 Skill 提示词片段 |

`SkillSearchDto` 支持按 `keyword`、`agentType`、`enabled`、`custom` 和 `source` 筛选；`source` 可匹配插件包名、`custom` 或 `builtin`。`/options` 只允许 `enabled=true`，AI 分析任务不能选择未启用 Skill。任务只保存 Skill ID，真正执行时读取最新 Skill 内容和工具边界。

`SkillSaveDto` 的 `knowledgeBaseIds` 用于绑定一个或多个 RAG 知识库。绑定后平台在每轮 Skill 会话中检索这些知识库的并集并自动注入系统提示词，不把它注册为 MCP 工具。未绑定知识库时不检索，也不回退全库。页面更新插件 Skill 时会写入数值 ID 并移除包内 `knowledgeBaseCodes`；下一次插件升级或重装会以包内声明重新覆盖。`source` 和 `editable` 由平台根据来源维护：插件包名标识安装归属，页面自定义 Skill 使用 `custom`，内置 Skill 使用 `builtin`。TypeScript 示例见[概览与接入](概览与接入.md#typescript)。

## VectorStoreQueryController

基础路径：`/api/v1/dih/vectorstore`

所有接口受 `app.ai.vectorstore.management.enabled` 控制，默认关闭。未启用时返回无权限错误。

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| GET | `/api/v1/dih/vectorstore/documents` | query `keyword?`、`source?` | 全部匹配文档 |
| GET | `/api/v1/dih/vectorstore/documents/list` | 分页、`keyword?`、`source?`、`knowledge_base_id?` | 分页文档，可按知识库过滤 |
| GET | `/api/v1/dih/vectorstore/document/{documentId}` | 文档 ID | 文档详情 |
| DELETE | `/api/v1/dih/vectorstore/document/{documentId}` | 文档 ID | 删除单文档 |
| DELETE | `/api/v1/dih/vectorstore/documents` | query `documentIds` | 批量删除 |
| POST | `/api/v1/dih/vectorstore/search` | query `query`、`topK=5`、`source?`、`knowledge_base_id?` | 相似度搜索列表 |
| GET | `/api/v1/dih/vectorstore/search` | 分页、`query`、`topK=5`、`source?`、`knowledge_base_id?` | 相似度搜索分页 |
| GET | `/api/v1/dih/vectorstore/retrieval-logs/list` | 分页、`knowledge_base_id?`、`requestType?`、`status?`、`keyword?` | 检索审计记录分页 |

`RagDocumentVo` 包含 `id`、`text`、`metadata`、`source`。`knowledge_base_id` 匹配文档 metadata 中的 `knowledge_base_id` 字段（构建知识库时写入），用于查看单个知识库已入库的文档。管理接口用于运维和排障，插件文档的正常入库由插件生命周期处理。

**检索审计**：每次相似度搜索（`MANUAL`）和问答或业务 Skill 触发的自动 RAG 检索（`CHAT`）都会写入 `t_rag_retrieval_log` 表，记录请求文本、TopK、来源筛选、命中数、状态、耗时、错误信息和命中结果摘要 JSON（`result_json`，单条内容截断 500 字符）。审计 `status` 只使用 `ok`、`no_match`、`empty_query`、`embedding_disabled`、`retrieval_error`；`no_knowledge_base`、`no_bound_knowledge_base`、`knowledge_base_lookup_error` 等细分原因会归并为 `retrieval_error`，精确原因应查看会话 `rag_search.reason` 或后端 RAG 日志。同一次检索的内存快照同时用于会话中的 `rag_search` 事件和审计记录，但查询与命中摘要最多展示 500 字。日志保存为 best-effort，失败不影响检索主流程。请求未指定 `knowledge_base_id` 时，按命中文档 metadata 中出现次数最多的知识库归属。`retrieval-logs/list` 的 `requestType` 取值为 `MANUAL` / `CHAT`，`keyword` 模糊匹配检索文本。

## RagDatasetController

基础路径：`/api/v1/dih/vectorstore/datasets`

数据集是 Markdown 文件的存储单元，文件保存在 `zenvis-rag` Bucket 的 `rag/datasets/{id}/...` 对象前缀下。数据库存储名称、来源、标签、描述、目录和文件数；`directory` 只是该 Bucket 内的对象键前缀，不能用于切换到默认 Bucket。

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| POST | `/api/v1/dih/vectorstore/datasets/add` | `RagDatasetDto` | 创建数据集 |
| POST | `/api/v1/dih/vectorstore/datasets/{id}/update` | `RagDatasetDto` | 更新基础信息 |
| DELETE | `/api/v1/dih/vectorstore/datasets/{id}` | 数据集 ID | 删除数据集及 MinIO 文件；被知识库引用时拒绝 |
| GET | `/api/v1/dih/vectorstore/datasets/list` | `RagDatasetSearchDto`（`name?`、`source?`、`tag?`、分页） | `PageRowsVo<RagDatasetVo>` |
| GET | `/api/v1/dih/vectorstore/datasets/options` | 无 | 知识库关联选择的数据集选项 |
| GET | `/api/v1/dih/vectorstore/datasets/{id}` | 数据集 ID | 数据集详情 |
| POST | `/api/v1/dih/vectorstore/datasets/{id}/upload` | multipart `file`，query/form `relativePath?` | 上传单个 `.md` 文件 |
| GET | `/api/v1/dih/vectorstore/datasets/{id}/files` | 数据集 ID | MinIO 文件列表，`name` 为相对数据集根目录的层级路径 |
| GET | `/api/v1/dih/vectorstore/datasets/{id}/files/content` | query `objectName` | 读取文件内容 |
| DELETE | `/api/v1/dih/vectorstore/datasets/{id}/files` | query `objectName` | 删除指定文件 |

`upload` 仅接受 `.md` 文件。传入 `relativePath`（如 `guide/intro.md`，对应浏览器 `File.webkitRelativePath`）时按目录层级存储；服务端会清洗路径，去除盘符、开头斜杠和 `..` 越级片段。上传后自动刷新数据集文件数。`files/content` 与 `files` 删除接口都校验 `objectName` 必须属于该数据集目录。

对象缺失或 MinIO 不可用时，文件列表、读取、上传、删除和知识库构建直接失败，不读取旧 `zenvis-attachments` 数据或本地文件。插件数据集由插件生命周期写入 `rag/plugins/{packageName}/{datasetCode}/{operationId}/...`，同样使用 `zenvis-rag`。

`RagDatasetDto` 字段：`name`（必填）、`source`、`tags`、`description`。`name` 在未删除的数据集范围内唯一，创建或更新为重名时返回「数据集名称已存在」（更新时排除自身）。唯一性为应用层校验，未加数据库唯一索引——表使用逻辑删除（`is_delete`），数据库级唯一约束会导致删除后无法重建同名数据集。

## RagKnowledgeBaseController

基础路径：`/api/v1/dih/vectorstore/knowledge-bases`

知识库关联一个或多个数据集，构建时将数据集中的 Markdown 文件切分、向量化写入 Redis Vector Store，并在文档 metadata 中写入 `knowledge_base_id`、`knowledge_base_name`、`knowledge_base_tags`。所有接口同样受 `app.ai.vectorstore.management.enabled` 控制。

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| POST | `/api/v1/dih/vectorstore/knowledge-bases/add` | `RagKnowledgeBaseDto` | 创建知识库并关联数据集 |
| POST | `/api/v1/dih/vectorstore/knowledge-bases/{id}/update` | `RagKnowledgeBaseDto` | 更新基础信息和关联数据集 |
| DELETE | `/api/v1/dih/vectorstore/knowledge-bases/{id}` | 知识库 ID | 删除知识库并清理 Redis 向量数据 |
| GET | `/api/v1/dih/vectorstore/knowledge-bases/list` | `RagKnowledgeBaseSearchDto`（分页） | `PageRowsVo<RagKnowledgeBaseVo>` |
| GET | `/api/v1/dih/vectorstore/knowledge-bases/{id}` | 知识库 ID | 知识库详情 |
| POST | `/api/v1/dih/vectorstore/knowledge-bases/{id}/build` | 知识库 ID | 异步触发向量化构建 |
| GET | `/api/v1/dih/vectorstore/knowledge-bases/{id}/logs` | 知识库 ID | 流式构建日志，出现「完成......」或「失败......」时结束 |

`RagKnowledgeBaseDto` 字段：`name`（必填）、`source`、`tags`、`description`、`dataset_ids`（必填，关联数据集 ID 列表）。`name` 在未删除的知识库范围内唯一，创建或更新为重名时返回「知识库名称已存在」（更新时排除自身），与数据集同为应用层校验。`build` 为异步任务，进度通过 `logs` 流式接口获取（最长 30 分钟）。查看知识库已入库文档请使用 `/documents/list?knowledge_base_id={id}`。

## AnalysisTaskController

基础路径：`/api/v1/system/analysis-task`

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| POST | `/api/v1/system/analysis-task/add` | `AnalysisTaskDto` | 创建后台分析任务 |
| DELETE | `/api/v1/system/analysis-task/{id}` | 任务 ID | 删除非活动任务 |
| DELETE | `/api/v1/system/analysis-task/bulk/{ids}` | 任务 ID 列表 | 批量删除非活动任务 |
| POST | `/api/v1/system/analysis-task/{id}/update` | `AnalysisTaskDto` | 完整更新非活动任务 |
| GET | `/api/v1/system/analysis-task/list` | `AnalysisTaskSearchDto` | 分页任务 |
| GET | `/api/v1/system/analysis-task/{id}/view` | 任务 ID | 详情、结果和结构化卡片 |
| POST | `/api/v1/system/analysis-task/{id}/enqueue` | 任务 ID | 清理旧结果并重新入队 |
| POST | `/api/v1/system/analysis-task/{id}/cancel` | 任务 ID | 取消等待、执行或待审批任务 |
| POST | `/api/v1/system/analysis-task/queue/run-once` | 无 | 原子认领一个到期任务并异步提交 |
| GET | `/api/v1/system/analysis-task/queue/status` | 无 | 队列、执行槽和挂起容量 |
| GET | `/api/v1/system/analysis-task/{id}/approvals/list` | `page`、`perPage` | 当前任务待审批请求 |
| POST | `/api/v1/system/analysis-task/{id}/approvals/{requestId}/decision` | `McpApprovalDecisionDto` | 任务审批决定 |

创建/更新请求主要字段：

```json
{
  "name": "最近7天 API 调用分析",
  "description": "分析调用趋势和异常点",
  "model": "auto",
  "prompt": "分析最近7天调用量、失败率和异常峰值。",
  "priority": 10,
  "scheduled_time": null,
  "approval_mode": "MANUAL",
  "skill_ids": ["continuous-analysis"]
}
```

该接口只管理一次性任务。`scheduled_time` 为空时立即进入队列；任务完成后保持终态。`list` 可用 `scheduleId` 筛选某个周期配置生成的任务，生成任务详情包含 `schedule_id` 和 `schedule_fire_time`。

`approval_mode` 必填：

- `AUTO`：`ALLOW` 直接执行，`ASK` 自动批准并记录，`DENY` 禁止。
- `MANUAL`：`ASK` 进入 `WAITING_APPROVAL`，等待任务创建人或超级管理员处理。

任务状态包括 `PENDING`、`RUNNING`、`WAITING_APPROVAL`、`CANCELING`、`SUCCESS`、`FAILED`、`CANCELED`。活动任务不能编辑或删除。重新入队会生成新的 `execution_id`，清除旧结果、错误、执行时间和旧 execution 工具授权。

任务审批决定支持 `approved`、`approved_task`、`rejected`。`approved_task` 仅对当前 execution 和精确 `tool_key` 持续有效。取消任务会终止待审批请求。任务对应的 MCP 工具见 [AI 分析任务工具](/08-API参考/MCPtool/AI分析任务工具.md)。

## AnalysisTaskScheduleController

基础路径：`/api/v1/system/analysis-task-schedule`

| 方法 | 路径 | 输入 | 返回/用途 |
| --- | --- | --- | --- |
| POST | `/add` | `AnalysisTaskScheduleDto` | 创建周期配置，从下一个 Cron 时间开始 |
| POST | `/{id}/update` | `AnalysisTaskScheduleDto` | 更新模板和下次触发时间 |
| GET | `/list` | `name?`、`enabled?`、分页 | 分页查询周期配置 |
| GET | `/{id}/view` | 配置 ID | 查询详情 |
| POST | `/{id}/enabled` | `{ "enabled": true }` | 启用或停用未来投递 |
| DELETE | `/{id}` | 配置 ID | 删除配置，不影响已生成任务 |

`AnalysisTaskScheduleDto` 包含名称、描述、模型、Prompt、优先级、审批模式、Skill、`cron_expression` 和 `enabled`。Cron 使用部署实例时区与 Spring 6 段格式。响应同时提供 `next_fire_time`、`last_fire_time`、`generated_count` 和 `last_error`。

## 相关使用与运维

- [AI 问答与会话](/04-AI与数据智能/AI问答与会话.md)
- [智能体任务与持久化运行](/04-AI与数据智能/智能体任务与持久化运行.md)
- [业务智能体与工作流](/04-AI与数据智能/业务智能体与工作流.md)
- [MCP 服务与工具审批](/04-AI与数据智能/MCP服务与工具审批.md)
- [AI 分析任务与 Skill](/04-AI与数据智能/AI分析任务与Skill.md)
- [RAG 与知识库运维](/04-AI与数据智能/RAG与知识库运维.md)
