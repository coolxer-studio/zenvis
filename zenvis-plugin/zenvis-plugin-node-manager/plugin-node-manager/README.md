# 节点管理器

节点管理器用于统一纳管服务器节点，并提供状态与资源监控、分组标签、批量命令/脚本、文件下发和交互式 Web Shell。插件同时交付一个独立的跨平台 Go Agent，平台通过 Agent HTTP 接口主动拉取状态和执行任务。

## 包信息

| 项目 | 内容 |
| --- | --- |
| 包名 | `com.coolxer.plugin.node.manager` |
| 版本 | 1.2.0 |
| 节点类型 | 首版仅 `HOST`，预留 `GATEWAY` / `ROUTER` / `OTHER` |
| 动态 API | `03_api/extend-node-manager-1.2.0.jar`（薄 JAR） |
| Agent | `04_ui/html-page/node-manager/downloads/` 下 5 个平台二进制 + `SHA256SUMS` |

## 使用顺序

1. 安装插件，确认 MySQL 迁移和 ClickHouse 两张 Meta 表创建成功。
2. 平台侧：为 Agent 配置 `security.allowed_source_cidrs`，填写平台访问 Agent 时使用的出口 IP/CIDR；为空时 Agent 拒绝启动。
3. 启动 Agent，在节点管理器中创建节点，`agent_id` 必须与 Agent 配置一致。创建节点时平台自动生成该节点的 Ed25519 签名密钥对。
4. 在节点详情页复制该节点的 Key ID 与公钥，写入 Agent 配置 `platform_public_keys`，重启（或 HUP 重载）Agent。
5. 平台默认每 30 秒拉取一次健康状态和资源指标，连续 3 次失败将节点标记为离线。
6. 在“周期任务中心”配置 Cron 周期任务；在“节点终端操作台”多节点分栏执行即时命令、广播输入并批量下发文件。

## 安全边界

- 所有 `/v1/**` Agent 接口依次经过源 IP 白名单、Ed25519 签名、业务处理；健康检查同样受限。
- 签名密钥按节点独立生成与保存：平台插件在“添加节点”时自动生成密钥对，私钥种子只存插件 MySQL，页面与 API 只返回公钥和 Key ID；每个节点可配置不同的 `platform_public_keys`。
- 默认完全忽略 `X-Forwarded-For`；只有显式开启代理信任并配置受信代理 CIDR 后才解析代理头。
- 不自动放行 `127.0.0.1` / `::1`，本机调试必须显式加入白名单。
- Agent 运行权限等于启动它的账户或服务账户，不提供 sudo、UAC 或提权接口。
- 菜单隐藏不等于 API 级 RBAC。高风险操作依赖平台登录与菜单授权；插件不保存操作审计，不记录 Shell 明文内容。
- 任务结果只保留受限大小的 stdout/stderr，不记录 Shell 明文输入输出和文件正文。

## 已知限制

- 任务中心为周期/定时任务（Cron），即时批量命令/脚本与文件下发统一在“节点终端操作台”完成。
- Agent 重启会丢失未完成的异步作业；平台会把目标标记失败并允许重试。
- Windows 优先使用 PowerShell 持久管道控制台；无 ConPTY 时交互体验弱于 Unix PTY，但会话状态仍在同一进程内保持。
- 文件下发前置条件：Agent `security.allowed_file_roots` 非空，目标路径位于允许根目录内。
- 卸载插件会删除 MySQL 业务表；MinIO 暂存桶中的历史对象不会自动删除，需按运维文档单独清理。

完整架构、协议、数据模型、API、部署与运维说明见 `00_doc/README.md`。
