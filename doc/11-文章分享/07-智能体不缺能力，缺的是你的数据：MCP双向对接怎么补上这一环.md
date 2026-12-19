> ZENVIS 产品解读 · 07

# 智能体不缺能力，缺的是你的数据：MCP 双向对接怎么补上这一环

让外面的智能体进来查数据，也让里面的智能体出去用工具

![图片](assets/07/01.png)

AI 编程助手和通用智能体已经能写代码、做分析，但它们有一个共同软肋：不知道你的业务数据。

模型再强，也只能在上下文里推理。检索、聚合、看板数据如果还锁在业务系统里，智能体给出的答案就只能靠猜。

ZenVis 的解法不是把数据复制一份喂给模型，而是用 MCP 把两头接上：外面的智能体进来查数据，里面的智能体出去用工具。

一个平台，两个方向。这就是 MCP 双向对接。

![图片](assets/07/02.png)

### 01｜先把 MCP 看成一只标准插座

MCP 是 Model Context Protocol，模型上下文协议。它不规定模型怎么思考，只规定智能体和工具之间怎么发现能力、怎么传参数、怎么拿结果。

可以把它理解成一只标准插座。智能体是插头，平台是插座；只要插头符合标准，接上就能取电。具体用什么模型、什么客户端，不再是前置条件。

ZenVis 在这张图上出现两次。

一次作为插座：把检索、实体、聚合、看板和分析任务封装成 MCP 工具。TraeWork 只是示例，WorkBuddy、Claude Code、Codex 等任何支持 MCP 的客户端，都可以接进来查业务数据。

一次作为插头：ZenVis 自己的数智中心也能连接外部 MCP Server，把浏览器自动化、图像生成、安全研判这些工具挂给内置智能体。

这不是导出数据，也不是给模型做微调。数据仍然留在平台里，权限仍然由平台判断；外部智能体每次取数，都要经过同一套服务、策略与审计。

### 02｜方向一：三步把 ZenVis 接进通用智能体

先看对外。让外面的智能体把 ZenVis 当成一个标准数据源。

第一步，开启 MCP 服务并生成访问令牌。七组内置服务共享同一个令牌，生产环境不要留空。

第二步，在客户端添加 MCP 配置。以检索服务为例，把 SSE 地址放进环境变量 ZENVIS\_SSE\_URL——格式是 http://:11001 加 /mcp/retrieval/sse——再填请求头：

```css
{
  ”mcpServers”: {
    ”zenvis-retrieval”: {
      ”url”: ”${ZENVIS_SSE_URL}”,
      ”headers”: {
        ”Authorization”:
          ”Bearer <访问令牌>”
      }
    }
  }
}
```

这里的 host、端口与路径都是示例，实际以发布环境的接口文档为准。访问令牌同样用环境变量或 Header 注入，不要写进截图或公共文档。

第三步，回到任务里直接提问。比如“最近 7 天，各平台的错误率是多少？”，智能体会自己选择 retrieval.aggregate 之类的工具，把自然语言翻译成查询，再返回真实结果。

接上之后，变化很具体：业务同事整理日报时，可以顺手问一句数据；运维排查异常时，结果直接来自生产系统，而不是另一份过期报表。

TraeWork 只是示例。只要客户端支持 MCP，并且能填 URL 与 Header，ZenVis 就能成为它的数据能力层。

![图片](assets/07/03.png)

### 03｜七组服务，89 个工具，别一次全开

ZenVis 内置七组 MCP 服务，一共 89 个工具：检索 22 个、可视化 21 个、分析任务 16 个、推送任务 11 个、元数据配置 10 个、数据应用 5 个、数据大屏 4 个。

每组有独立的 SSE 端点，七组共享一个访问令牌。按业务域拆开的好处是边界清楚：客户端可以只接检索，暂时不碰配置；也可以只接看板，不开放任务调度。

边界也要看清。retrieval 以只读为主；config、push-task、visualization、analysis-task、data-app 和 dashboard 都包含写工具。写工具默认会进入 ASK 审批，不会因为客户端连上了就自动放开。

实用建议是：检索场景先接 retrieval；需要改配置再接 config；需要看板再接 visualization。只把当前任务真正需要的工具放进上下文，智能体选择更稳，风险也更小。

![图片](assets/07/04.png)

### 04｜方向二：给内置智能体接上外部工具箱

反方向是 ZenVis 作为 MCP Client，连接外部服务端，把它声明的工具交给内置智能体使用。

三个典型例子：

- Playwright MCP：负责浏览器自动化与页面巡检，Streamable HTTP 传输，端点填 `/mcp`，不需要外部凭据。

- FAL MCP Server：负责文生图、图生图与图像编辑，SSE 传输，端点填 `/sse`，凭据通过环境变量注入。

- TraceHub 插件 MCP：负责 IOC、IP 地理与事件研判，SSE 传输，端点填 `/sse`，提供 4 个只读工具。


前两个是三方开源服务，第三个是 ZenVis 配套自研插件。传输方式跟着服务走：SSE 服务填 /sse，Streamable HTTP 服务填 /mcp，两边都原生直连，不需要先统一转成 SSE。

接入顺序也有讲究：先保存为停用，确认地址和凭据没问题再启用；启用后刷新，平台会执行 listTools，把对方当前声明的工具发现出来；最后配 Agent scope 与工具策略。

凭据只放在 Headers 或环境变量里，不要写进截图、工单和插件包。示例端口以实际发布为准。

![图片](assets/07/05.png)

### 05｜工具不是全开：五层收缩，最后才判断

工具出现在目录里，不代表任何智能体都能调用。ZenVis 先收缩候选集合，再判断每个工具的有效策略。

- 已注册工具：89 个内置工具，加上外部服务发现的工具。

- 全局 MCP 开关：`app.ai.mcp.enabled`，总开关。

- Agent scope：`default=*`、`none` 或指定 server list。

- Skill allowlist：精确到 local 与 mcp 工具名。

- 有效策略：配置覆盖存在用配置值，否则用工具声明的默认策略。


收缩之后，每个工具落到三档之一：

- ALLOW：满足范围后直接执行，但仍然写审计。

- ASK：先创建审批请求，展示工具、参数、风险与授权范围。

- DENY：永远不执行，优先级最高，会话授权和任务授权都盖不过它。


读工具默认 ALLOW / LOW，写工具默认 ASK / HIGH。写入、改名、删除、应用配置、创建任务和运行调度，通常都在 ASK 这一档。

所以策略不是给 89 个工具各打一个开关，而是先把候选集合收缩到真正需要的那几个，再决定直接放行、必须审批，还是彻底禁止。

![图片](assets/07/06.png)

### 06｜审批是一条状态机，不是弹窗

Agent 请求一个 ASK 工具，系统先创建 PENDING 审计记录；批准后进入 APPROVED，真正执行时是 RUNNING，最后落到 SUCCEEDED 或 FAILED。

被拒绝是 REJECTED，超时是 EXPIRED，取消是 CANCELLED。如果有效策略是 DENY，直接进入 DENIED，不会执行底层工具。

授权范围有四种：

- ONCE：只批准当前 `request_id`。

- SESSION：覆盖当前用户、当前会话与精确工具。

- RUN：覆盖当前持久化 Agent Run 与精确工具。

- TASK：覆盖当前任务 execution 与精确工具。


等待规则也不同。聊天内联审批默认 300 秒超时；持久化 Agent Run 可以等 24 小时，等待期间释放 worker，不占执行线程，超时后 Run 进入 PAUSED。

服务重启时，PENDING 和 APPROVED 的审批保留；已经进入 RUNNING 但结果没落库的调用会标记为 UNKNOWN，Run 暂停，禁止盲目重放可能已经生效的写操作。

每次调用都写审计，记录 request\_id、工具身份、策略、授权范围、状态、用户、会话或 Run，以及参数和结果摘要。审批只控制工具是否执行，不替代业务流程里的业务确认；已经产生的外部副作用，也不会自动回滚。

![图片](assets/07/07.png)

### 写在最后

两个方向合起来，才叫双向对接。对外，ZenVis 把检索、聚合、看板数据封装成 MCP 工具；对内，它把浏览器、图像生成、安全研判这些外部能力装进智能体。

中间靠五层收缩和审批审计，把能力关在可控范围内。对企业来说，这不是多接一个 AI 入口，而是把 AI 从“会聊”推进到“能查、能调、能落地”。

智能体不再需要把数据复制走，也不需要绕开权限体系。MCP 解决的是 AI 怎么用上业务数据和工具；再往下，是 DIH 数智中心的全景。

下一篇，我们把 DIH 数智中心整体打开：问答、六个业务智能体、持久化运行、技能、知识库。工具只是入口，水面下是整套能力。

![图片](assets/07/08.png)

* * *

项目官网 [zenvis.coolxer.com](https://link.juejin.cn?target=https%3A%2F%2Fzenvis.coolxer.com "https://zenvis.coolxer.com")

开源仓库 [github.com/coolxer-stu…](https://link.juejin.cn?target=https%3A%2F%2Fgithub.com%2Fcoolxer-studio%2Fzenvis "https://github.com/coolxer-studio/zenvis")

开源协议 Apache-2.0

<!-- zenvis-wechat
title: 智能体不缺能力，缺的是你的数据：MCP 双向对接怎么补上这一环
category: technical
tags: ZenVis, MCP, 智能体
author: ZenVis 团队
digest: 让外面的智能体进来查数据，也让里面的智能体出去用工具
cover: assets/07/01.png
content_source_url: https://juejin.cn/post/7710262870714220587
need_open_comment: 0
only_fans_can_comment: 0
-->
