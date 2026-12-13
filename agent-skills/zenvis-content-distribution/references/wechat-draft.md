# 微信公众号草稿接口与配置

## 前置条件

使用者需要在微信公众平台完成：

1. 创建或确认公众号，取得 AppID 和 AppSecret。
2. 在“设置与开发 → 基本配置”中配置 API IP 白名单，加入执行脚本机器的公网出口 IP。
3. 确认账号具备草稿箱、素材和图文发布相关接口权限。
4. 在本地配置环境变量或仓库根目录的 `.zenvis/.env`。

`.zenvis/.env` 已被 Git 忽略。进程环境变量优先于文件值。

```bash
ZENVIS_WECHAT_APPID='<APPID>'
ZENVIS_WECHAT_APPSECRET='<APPSECRET>'
ZENVIS_DOC_HOST='doc_server'
ZENVIS_DOC_TARGET='/usr/share/zenvis-page'
ZENVIS_DOC_BASE_URL='https://zenvis.coolxer.com'
```

不要把真实值写入文章、计划文件、命令示例、测试或提交。

## 调用链

脚本只调用以下接口：

| 步骤 | 接口 | 用途 |
| --- | --- | --- |
| 1 | `POST /cgi-bin/stable_token` | 获取稳定 access token |
| 2 | `POST /cgi-bin/material/add_material?type=image` | 上传封面，取得永久 `media_id` |
| 3 | `POST /cgi-bin/media/uploadimg` | 上传正文图片，取得正文 URL |
| 4 | `POST /cgi-bin/draft/add` | 创建图文草稿 |

接口域名均为 `https://api.weixin.qq.com`。脚本不调用群发、发布或删除接口。

`draft/add` 的正文负载包含：

- `article_type: news`
- `title`、`author`、`digest`
- `content`：脚本将受控 Markdown 子集转换为带内联样式的 HTML
- `content_source_url`：官网文章地址
- `thumb_media_id`：封面永久素材 ID
- `need_open_comment`、`only_fans_can_comment`

## Markdown 支持范围

微信草稿支持：

- 标题 1–6；
- 段落、粗体、斜体、删除线、行内代码；
- 无序和有序列表；
- 引用；
- 围栏代码块；
- 普通链接和本地图片；
- 简单管道表格。

原始 HTML 会被转义，不会直接进入公众号正文。Mermaid 代码块会被拒绝，因为微信不会执行 Mermaid；请改为真实截图或预先渲染的图片。

## 图片限制

- 封面：JPG/PNG，最大 10 MB，建议 2.35:1。
- 正文图片：JPG/PNG，单张最大 1 MB。
- 所有 Markdown 图片必须位于 `doc/11-文章分享/assets/<slug>/`。
- 远程图片不会自动抓取，必须先保存到文章资产目录。

## 常见错误

| 错误 | 处理 |
| --- | --- |
| `40164` / `61004` | 当前出口 IP 不在公众号白名单；由使用者在公众平台配置 |
| `40013` | AppID 无效 |
| `40125` | AppSecret 无效 |
| `40001` / `42001` | access token 失效；脚本会重新获取一次，仍失败则停止 |
| 封面素材上传失败 | 检查格式、体积、素材接口权限和账号类型 |
| `draft/add` 网络超时 | 草稿状态不确定；先检查草稿箱，确认未创建后再使用 `--retry-uncertain` |

脚本不会在错误信息中输出 AppSecret、access token 或完整带凭据 URL。

## 确认与幂等

`prepare` 会分别为官网和公众号生成 12 字符确认码。文章、元数据或图片任一变化都会改变确认码并使旧确认失效。

成功创建草稿后，`media_id` 写入 `.zenvis/publishing/<slug>/plan.json`：

- 重复执行默认返回已有 `media_id`，不重复创建；
- `--force-new-draft` 用于用户明确要求再建一份草稿；
- `--retry-uncertain` 只用于确认上一次超时请求没有在草稿箱生成内容之后。

