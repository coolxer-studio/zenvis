# 动态 API

前缀：`/api/v1/plugin/com.coolxer.plugin.node.manager`

仅使用 GET/POST，响应统一 `ResponseWrap`：`{status,msg,data}`，成功 `status=0`。

## 路由

| 路由组 | 接口 |
| --- | --- |
| 节点 | `GET /nodes`、`GET /nodes/{id}`、`GET /nodes/{id}/key`、`POST /nodes/{id}/key/rotate`、`GET /nodes/options`、`POST /nodes/create`、`POST /nodes/update`、`POST /nodes/delete`、`POST /nodes/test`、`POST /nodes/refresh`、`POST /nodes/bulk` |
| 监控 | `GET /nodes/{id}/metrics?hours=24`、`GET /overview` |
| 分组/标签 | `GET /groups/tree`、`POST /groups/create`、`POST /groups/update`、`POST /groups/delete`、`GET /tags`、`POST /tags/create`、`POST /tags/update`、`POST /tags/delete` |
| 周期任务 | `GET /tasks`、`GET /tasks/{id}`、`POST /tasks/create`、`POST /tasks/{id}/toggle`、`POST /tasks/{id}/run`、`POST /tasks/{id}/cancel`、`POST /tasks/{id}/retry` |
| 上传 | `POST /uploads/init`、`POST /uploads/{id}/parts`、`POST /uploads/{id}/complete`、`GET /uploads/{id}` |
| 终端操作台 | `POST /console/file-run` |
| Web Shell | `POST /shell/sessions`、`POST /shell/sessions/{id}/input`、`GET /shell/sessions/{id}/output`、`POST /shell/sessions/{id}/resize`、`POST /shell/sessions/{id}/close` |
| 设置 | `GET /settings`、`POST /settings/save`、`GET /agent/manifest` |

## 节点

创建/更新请求字段：`name`、`agent_id`、`agent_url`、`node_type`、`group_id`、`enabled`、`tls_skip_verify`、`tag_ids`。

- `node_type` 首版只接受 `HOST`。
- `agent_url` 只接受 `http/https`，不允许 userinfo。
- 更新时 `tag_ids` 为 `null` 表示保留现有标签；传数组则整体替换。

## 周期任务

`POST /tasks/create` 只创建周期任务定义（`COMMAND` / `SCRIPT`，`cron_expr` 必填）：

```json
{
  "name": "巡检",
  "task_type": "COMMAND",
  "cron_expr": "0 */5 * * * ?",
  "schedule_enabled": true,
  "target_type": "NODES",
  "target_ids": [1, 2],
  "command": "uptime",
  "timeout_seconds": 60
}
```

- `task_type` 仅 `COMMAND`、`SCRIPT`；`SCRIPT` 使用 `script_content` 和可选 `interpreter`、`args`。
- `cron_expr` 为 Spring Cron 表达式；定义记录状态为 `ENABLED` / `DISABLED`。
- 目标 `GROUP` 包含全部后代；`ALL` 使用全部启用节点；创建时快照目标节点，之后新增/删除节点需重新编辑保存。
- `POST /tasks/{id}/toggle`：启停周期任务（执行实例不可启停）。
- `POST /tasks/{id}/run`：为周期任务立即执行一次，创建执行实例（`schedule_run_of_task_id` 关联定义）。
- 执行实例复用任务状态机（`PENDING` → `RUNNING` → 终态），`POST /tasks/{id}/cancel` 可取消运行中的执行实例；`POST /tasks/{id}/retry` 创建新实例并只重试失败/超时/取消的目标。

## 终端操作台文件下发

`POST /console/file-run`（即时，不落任务记录）：

```json
{
  "node_ids": [1, 2],
  "file_upload_id": 3,
  "target_path": "/data/znm-files/a.tar.gz",
  "file_mode": "0644",
  "overwrite": false
}
```

返回逐节点结果 `[{node_id,status,result|error}]`；Agent 未配置 `allowed_file_roots` 时该节点返回失败。

## 上传

1. `POST /uploads/init`：`{file_name,size,mode,overwrite}`，返回 `id`、`chunk_size`。
2. `POST /uploads/{id}/parts?offset=0&part_no=1`：原始二进制 body，头 `X-Part-Sha256` 为分块 SHA-256。
3. `POST /uploads/{id}/complete`：分块完整后标记完成。
4. 在节点终端操作台的“文件下发”中填写返回的 `id` 与目标路径。

分块必须按 offset 顺序上传。重复 part_no 会返回冲突；offset 不匹配会拒绝。

## Web Shell

- 创建会话保存平台 `session_id` 与 Agent `session_id` 映射。
- 输入使用 `data_base64`。
- 输出使用 `cursor` 和 `wait_ms` 长轮询，返回 `data_base64`、`eof`、`gap`。
- 不支持 DELETE，关闭使用 POST。

## 错误与脱敏

- 400：参数错误；403：未登录或无写权限；404：对象不存在；409：冲突；503：数据库、MinIO 或指标存储不可用。
- Agent 连接错误统一返回“无法连接 Agent，请检查地址、网络和白名单”，详细异常只写后端日志。
- 不返回 SQL、堆栈、签名私钥或下游敏感响应。
