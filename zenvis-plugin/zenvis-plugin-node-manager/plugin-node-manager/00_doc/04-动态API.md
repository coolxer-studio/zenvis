# 动态 API

前缀：`/api/v1/plugin/com.coolxer.plugin.node.manager`

除任务删除使用 `DELETE` 外，其余接口使用 GET/POST；响应统一 `ResponseWrap`：`{status,msg,data}`，成功 `status=0`。

## 路由

| 路由组 | 接口 |
| --- | --- |
| 节点 | `GET /nodes`、`GET /nodes/{id}`、`GET /nodes/{id}/key`、`GET /nodes/{id}/deploy-commands`、`POST /nodes/{id}/key/rotate`、`GET /nodes/options`、`POST /nodes/create`、`POST /nodes/update`、`POST /nodes/delete`、`POST /nodes/test`、`POST /nodes/refresh` |
| 监控 | `GET /nodes/{id}/metrics?hours=24`、`GET /overview`、`GET /overview/metrics?hours=24` |
| 组别/标签 | `GET /groups`、`POST /groups/create`、`GET /tags`、`POST /tags/create`、`POST /tags/update`、`POST /tags/delete` |
| 任务 | `GET /tasks/definitions`、`GET /tasks/runs`、`GET /tasks/{id}`、`POST /tasks/create`、`POST /tasks/{id}/toggle`、`POST /tasks/{id}/run`、`POST /tasks/{id}/cancel`、`POST /tasks/{id}/retry`、`DELETE /tasks/{id}` |
| 任务文件 | `POST /files/chunk/start`、`POST /files/chunk/part`、`POST /files/chunk/complete`、`GET /files/{id}` |
| 终端操作台 | `POST /console/file-run` |
| Web Shell | `POST /shell/sessions`、`POST /shell/sessions/{id}/input`、`GET /shell/sessions/{id}/output`、`POST /shell/sessions/{id}/resize`、`POST /shell/sessions/{id}/close` |
| 设置 | `GET /settings`、`POST /settings/save`、`GET /agent/manifest` |

`POST /settings/save` 支持 `public_base_url`，用于生成 Agent 下载链接；只接受 `http(s)://host[:port]`，不能包含路径、查询参数或片段。留空时由 `GET /agent/manifest` 根据请求地址自动识别。

## 节点

创建/更新请求字段：`name`、`agent_id`、`agent_url`、`node_type`、`group_id`、`enabled`、`tls_skip_verify`、`tag_ids`。

- `node_type` 首版只接受 `HOST`。
- `agent_url` 只接受 `http/https`，不允许 userinfo。
- `group_id` 为单组别精确筛选；`GET /nodes` 支持 `tag_ids=1,2`，多个标签按任一命中，并与其他筛选条件 AND 组合。
- 更新时 `tag_ids` 为 `null` 表示保留现有标签；传数组则整体替换。

`GET /nodes`、`GET /nodes/{id}` 与 `GET /overview` 中的节点对象包含最新快照字段：

- `ip_address`、`ip_addresses`：Agent 上报的主 IP 与全部非回环地址。
- `cpu_cores`、`uptime_seconds`、`cpu_percent`。
- `memory_total_bytes`、`memory_used_bytes`、`memory_percent`。
- `disk_total_bytes`、`disk_used_bytes`、`disk_percent`。

Agent 未上报时，IP 为 `null`、容量/核心数为 `0`，页面显示 `-`。

### 一键部署命令

`GET /nodes/{id}/deploy-commands` 返回节点当前签名公钥与五个平台的完整安装命令，供节点详情“Agent 部署”面板直接复制执行：

- `ready=false` 时 `commands` 为空，`warning` 给出阻断原因（例如公钥尚未生成）。
- 命令固定使用 `--allow 0.0.0.0/0` 和 `--force`，并沿用 Agent 默认监听 `0.0.0.0:18471`。
- `security_note` 提示 `0.0.0.0/0` 属于宽安全模式；安装后应收紧 `security.allowed_source_cidrs`。
- `commands` 固定包含 Linux x86_64、Linux ARM64、macOS Intel、macOS Apple Silicon 和 Windows x64；`suggested=true` 表示与节点已上报的系统和架构匹配。

## 组别与标签

- `GET /groups` 返回平铺组别列表，按名称排序并包含 `node_count`。
- `POST /groups/create` 只使用 `name`、`description`。
- 组别名称必填且唯一；空名称返回 400，重名返回 409。
- 节点新增/编辑时 `tag_ids` 为多选数组，组别仍为单选。

## 监控

`GET /overview` 返回节点、任务、组别/标签计数，并在 `cluster` 中返回当前在线节点汇总：

```json
{
  "cluster": {
    "online_nodes": 2,
    "total_cores": 16,
    "avg_cpu_percent": 19.7,
    "memory_total_bytes": 34359738368,
    "memory_used_bytes": 17179869184,
    "memory_percent": 50.0,
    "disk_total_bytes": 536870912000,
    "disk_used_bytes": 161061273600,
    "disk_percent": 30.0,
    "last_sample_time": "2026-12-06T12:33:08Z"
  }
}
```

`GET /overview/metrics?hours=24` 返回集群聚合时间序列；`GET /nodes/{id}/metrics?hours=24` 返回单节点聚合时间序列。`hours` 限制在 1–720，页面使用 1、6、24、168：

| 时间范围 | 聚合桶 |
| --- | --- |
| 1 小时 | 1 分钟 |
| 6 小时 | 5 分钟 |
| 24 小时 | 15 分钟 |
| 7 天 | 60 分钟 |

- CPU 为各节点桶内平均值的平均。
- 内存/磁盘利用率为 `SUM(used) / SUM(total) * 100`。
- 网络吞吐为各节点桶内平均速率之和。
- 当前水位只统计 `ONLINE` 节点；趋势统计启用节点在窗口内的历史采样。

## 任务

任务主表通过 `record_type` 区分 `DEFINITION`（任务定义）和 `RUN`（执行记录）。`GET /tasks/definitions` 与 `GET /tasks/runs` 分别返回两栏列表，均支持 `page`、`per_page`、`status`、`task_type` 和 `keyword` 筛选。

`POST /tasks/create` 创建任务定义，支持周期和一次性定时：

```json
{
  "name": "巡检",
  "task_type": "COMMAND",
  "schedule_mode": "CRON",
  "cron_expr": "0 */5 * * * ?",
  "schedule_enabled": true,
  "target_type": "NODES",
  "node_ids": [1, 2],
  "command": "uptime",
  "timeout_seconds": 60
}
```

- `task_type` 支持 `COMMAND`、`SCRIPT`、`FILE_DISTRIBUTION`；`SCRIPT` 使用 `script_content` 和可选 `interpreter`、`args`。
- `schedule_mode=CRON` 时 `cron_expr` 必填，定义状态为 `ENABLED` / `DISABLED`；`schedule_mode=ONCE` 时 `scheduled_time` 必填且必须是将来时间，定义状态为 `SCHEDULED`，执行后转为 `COMPLETED` 并保留，可手动重跑。
- 目标可用 `target_type` + `node_ids` / `group_id` / `tag_ids`，也可直接传 `target_ids`；`GROUP` 表示单组别，`TAG` 为多标签任一命中，`ALL` 使用全部启用节点。创建时快照目标节点。
- `FILE_DISTRIBUTION` 需先通过任务文件接口上传并得到 `file_id`，创建时传 `file_id`、`target_path`、`file_mode`、`overwrite`。
- `POST /tasks/{id}/toggle`：仅适用于周期任务；`POST /tasks/{id}/run`：对定义立即执行，一次性任务手动执行不取消原计划。
- `POST /tasks/{id}/cancel`、`POST /tasks/{id}/retry` 仅适用于执行记录；重试只选择失败/超时/取消/跳过的目标，并继续引用原任务文件。
- `DELETE /tasks/{id}`：删除定义时级联删除执行记录、目标、事件和归属文件；删除执行记录只删除该记录。运行中的记录返回 409，需先取消。
- `GET /tasks/{id}` 返回详情；执行记录额外包含 `events` 时间线、目标进度和结构化 `result`（`exit_code`、`stdout`、`stderr`、`truncated`、Agent 时间戳；文件任务包含 `destination`、`bytes`、`agent_upload_id` 等）。

## 终端操作台文件下发

`POST /console/file-run`（同步执行，并自动创建 `trigger_type=TERMINAL` 的文件下发执行记录）：

```json
{
  "node_ids": [1, 2],
  "file_id": 3,
  "target_path": "/data/znm-files/a.tar.gz",
  "file_mode": "0644",
  "overwrite": false
}
```

返回逐节点结果 `[{run_id,node_id,status,result|error}]`；可在任务中心执行记录中查看该 `run_id` 的时间线和结果。Agent 未配置 `allowed_file_roots` 时该节点返回失败。

## 任务文件

文件上传遵循 AMIS 6.7 分块协议，浏览器在任务表单或终端下发弹窗中直接上传：

1. `POST /files/chunk/start`：`{filename}`，返回 `uploadId`、`key`、`chunkSize`。
2. `POST /files/chunk/part`：multipart 表单字段 `uploadId`、`partNumber`、`partSize`、`file`；可选请求头 `X-Part-Sha256`。支持乱序分块，同一分块重复上传且内容一致时幂等返回。
3. `POST /files/chunk/complete`：`{uploadId,key,filename,partList:[{partNumber,eTag}]}`，校验分块连续、总大小和摘要后返回 `{value,filename,size}`；`value` 即文件 ID，可直接作为任务表单的 `file_id`。
4. `GET /files/{id}`：查询文件状态、大小、归属任务和分块列表。

旧 `/uploads/*` 接口已移除。单流上传上限默认 5 GiB；分块大小使用运行参数 `chunk_bytes`（默认 8 MiB）。

## Web Shell

- 创建会话保存平台 `session_id` 与 Agent `session_id` 映射。
- 输入使用 `data_base64`。
- 输出使用 `cursor` 和 `wait_ms` 长轮询，返回 `data_base64`、`eof`、`gap`。
- 不支持 DELETE，关闭使用 POST。

## 错误与脱敏

- 400：参数错误；403：未登录或无写权限；404：对象不存在；409：冲突；503：数据库、MinIO 或指标存储不可用。
- Agent 连接错误统一返回“无法连接 Agent，请检查地址、网络和白名单”，详细异常只写后端日志。
- 不返回 SQL、堆栈、签名私钥或下游敏感响应。
