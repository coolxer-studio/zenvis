# Agent 协议与安全

## 接口

统一前缀 `/v1`，响应为 `{status,msg,data}`：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/health` | 协议版本、agent_id、版本、主机、OS、架构、主 IP、全部网卡地址、uptime、服务器时间 |
| GET | `/metrics` | 主 IP、全部网卡地址、CPU 核心数与利用率、内存/磁盘容量与利用率、负载、网络速率、进程数、uptime 等 |
| POST | `/jobs` | 创建命令或脚本异步作业 |
| GET | `/jobs/{id}` | 查询作业状态、退出码、stdout/stderr、截断标记 |
| POST | `/jobs/{id}/cancel` | 取消作业并杀进程树 |
| POST | `/files/uploads` | 初始化文件上传 |
| POST | `/files/uploads/{id}/chunks?offset=` | 上传分块，需 `X-Zenvis-Chunk-Sha256` |
| POST | `/files/uploads/{id}/complete` | 完成上传并原子重命名 |
| GET | `/files/uploads/{id}` | 查询上传进度 |
| POST | `/shell/sessions` | 创建终端会话 |
| POST | `/shell/sessions/{id}/input` | 输入 Base64 数据 |
| GET | `/shell/sessions/{id}/output` | 按游标长轮询输出 |
| POST | `/shell/sessions/{id}/resize` | 调整终端行列 |
| POST | `/shell/sessions/{id}/close` | 关闭会话 |

## 地址采集

- 只采集已启用、非回环、非链路本地、非组播接口地址。
- `ip_address` 优先物理网卡 IPv4，其次物理网卡 IPv6，最后回退虚拟网卡。
- `ip_addresses` 返回全部非回环地址，平台保存为节点最新快照；不保存历史 IP。

## 三段校验

所有 `/v1/**` 请求严格按以下顺序处理：

1. **源 IP 白名单**：失败立即 `403`，不读取请求体、不暴露白名单内容、不进入签名校验。
2. **Ed25519 签名**：时间窗口 ±300 秒、nonce 防重放、body SHA-256 校验、node_id 必须等于 Agent 的 `agent_id`。
3. **业务处理**。

不存在白名单外的健康检查或调试例外。即使签名合法，来源 IP 不在白名单仍拒绝。

## 签名

请求头：

- `X-Zenvis-Key-Id`
- `X-Zenvis-Node-Id`
- `X-Zenvis-Timestamp`
- `X-Zenvis-Nonce`
- `X-Zenvis-Body-Sha256`
- `X-Zenvis-Signature`

签名原文：

```text
METHOD
PATH_WITH_QUERY
TIMESTAMP
NONCE
BODY_SHA256
NODE_ID
```

`PATH_WITH_QUERY` 使用原始转义路径和原始查询串。签名为 Ed25519 原始 64 字节的 Base64。

## 源地址白名单

配置：

```yaml
security:
  allowed_source_cidrs:
    - 203.0.113.10/32
    - 2001:db8::/64
  trust_proxy_headers: false
  trusted_proxy_cidrs: []
```

- 支持 IPv4、IPv6、单 IP 和 CIDR；IPv4-mapped IPv6 会归一化。
- 列表缺失或为空时 Agent 启动失败并输出明确错误。
- 默认只使用 TCP `RemoteAddr`，完全忽略 `X-Forwarded-For` / `X-Real-IP`。
- 仅当 `trust_proxy_headers=true` 且直接来源位于 `trusted_proxy_cidrs` 时，才从右向左跳过受信代理并取第一个非受信地址。
- 不自动放行回环地址；本机调试必须显式配置 `127.0.0.1/32` 或 `::1/128`。
- `0.0.0.0/0`、`::/0` 可配置，但启动日志会给出高风险警告。

## 文件安全

- `security.allowed_file_roots` 为空时文件下发直接拒绝。
- 目标路径必须是允许根目录内的绝对路径；拒绝 `..`、符号链接逃逸和越界路径。
- 写入使用同目录 `.part` 临时文件，完成时 `Sync` 后原子重命名。
- 权限必须是八进制 `0644` 形式，拒绝 setuid/setgid/sticky 位。
- 每个分块校验 SHA-256；平台分块大小默认 8 MiB。

## 作业与终端安全

- 作业并发、默认/最大超时和 stdout/stderr 各 1 MiB 上限可配置。
- 取消作业会杀进程组/进程树；Agent 重启后未完成作业丢失。
- 脚本内容以 `0700` 临时文件落盘，执行后清理。
- 终端最大会话数和空闲超时可配置；输出使用 1 MiB 环形缓冲，落后客户端会收到 `gap=true`。
- Agent 运行身份就是启动它的账户/服务账户，不提供提权接口。
