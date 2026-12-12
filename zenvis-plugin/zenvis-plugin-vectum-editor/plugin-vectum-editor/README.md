# 数据推送可视化编辑器插件

## 概述

本插件把纯前端的 Vector 配置构建器托管到 Zenvis，用于可视化编辑 Vectum/Vector 数据推送配置。使用者可以在画布中连接 sources、transforms 和 sinks，在代码视图中切换 YAML、JSON、TOML，导入本地配置或导出下载，并在浏览器内完成字段级 schema 检查。

插件本身不提供配置持久化、任务发布、实例管理或账号配对能力，正常编辑与导出流程不调用 Zenvis 后端接口。需要保存或发布配置时，请导出文件后交给 Vectum 或目标 Vector 实例办理。

## 插件信息

| 项目 | 值 |
| --- | --- |
| 插件名称 | 数据推送可视化编辑器 |
| 包名 | `com.coolxer.plugin.vectum.editor` |
| 版本 | 1.0.0 |
| 作者 | CoolXer |
| 图标 | `icon.png` |
| 菜单类型 | `HTML_PAGE` |
| 菜单名称 | 数据推送编辑器 |

## 能力范围

- 画布编辑：拖拽连接数据源、转换和输出端，查看数据流拓扑；
- 代码编辑：YAML、JSON、TOML 三种格式切换，提供语法高亮与补全；
- 配置导入：选择本地文件或粘贴配置文本，单次导入上限 1 MiB；
- 配置导出：下载 YAML/JSON/TOML 文件，或复制到剪贴板；
- 本地校验：基于随包附带的 Vector 0.58 目录做字段级 schema 检查；
- 纯静态运行：页面、脚本、样式和字体全部随插件发布，不依赖外部 CDN。

## 数据模型

本插件是纯前端静态工具，不定义 Meta 实体，不创建 ClickHouse 表，不注册推送任务、MySQL 迁移、动态 API、MCP 连接、RAG 数据集或运行时 Skill。

| 目录 | 内容 |
| --- | --- |
| `01_meta/` | 无 Meta 定义（仅 `.gitkeep`） |
| `02_push-task/` | 无推送任务（仅 `.gitkeep`） |
| `03_api/` | 无动态 API 和 MySQL 迁移（仅 `.gitkeep`） |
| `04_ui/` | 静态 HTML 配置编辑器 |
| `05_dashboard/` | 无看板配置（空数组） |
| `06_menu/` | 单个 `HTML_PAGE` 菜单 |
| `07_mcp/` | 无 MCP 连接（空数组） |
| `08_rag/` | 未声明插件 RAG（仅 `.gitkeep`） |
| `09_skill/` | 无运行时 Skill（仅 `.gitkeep`） |

## UI 页面

静态页面位于：

```text
04_ui/html-page/vector-config-builder/
├── index.html
├── favicon.svg
├── assets/
└── fonts/
```

安装后运行时路径：

```text
/zenvis/html-page/com.coolxer.plugin.vectum.editor/vector-config-builder/index.html
```

`index.html` 使用相对的 `./assets/...` 引用，`assets` 中的动态 chunk 和 `fonts` 使用相对路径，可以在插件安装后的子目录中正常加载。页面代码直接来自 `vector-config-builder` 的生产构建产物，未修改编译后的脚本和样式。

## 菜单

| 菜单项 | 类型 | 参数 |
| --- | --- | --- |
| 数据推送编辑器 | `HTML_PAGE` | `/zenvis/html-page/com.coolxer.plugin.vectum.editor/vector-config-builder/index.html` |

菜单安装为一级菜单，不会自动授予任何角色。安装完成后需要在「角色权限」中为需要的角色分配「数据推送编辑器」菜单。

## 使用方式

1. 在插件管理页面上传并安装构建产物。
2. 在「角色权限」中为目标角色分配「数据推送编辑器」菜单。
3. 从左侧菜单进入编辑器。
4. 使用「导入」加载已有 YAML、JSON 或 TOML，或用「示例」从内置模板开始。
5. 在画布中添加并连接组件，或切换到代码视图直接编辑配置。
6. 使用编辑器内的本地检查确认字段级问题，再用「导出」下载或复制配置。
7. 将导出的配置交给 Vectum 创建或更新数据推送任务。

## 数据保存与安全边界

- 配置内容只在当前浏览器标签页内处理，不上传 Zenvis 服务端，也不写入插件目录。
- 导出的配置可能包含数据源地址、目标地址、字段和密钥引用名称；分享或提交前应确认数据边界。
- 编辑器的界面偏好和必要的本地状态可能保存在当前 Zenvis 站点的浏览器 `localStorage` 中；清除站点数据会同时影响同源页面的本地存储。
- 本插件不提供登录、权限、审计、加密、脱敏或服务端版本管理，不应直接用于保存敏感生产凭据。
- 密钥字段应使用 Vector 密钥引用或环境变量，不要在配置中写入明文密码、Token 或私钥。

## 运行环境与限制

- 推荐使用最新版 Chrome、Edge、Firefox 或 Safari。
- 编辑器基于 Vector 0.58 组件目录生成，配置检查只覆盖字段级 schema，不编译 VRL、不校验凭据、不访问运行环境文件系统。
- Vectum 当前文档标注支持 Vector 0.35+；不同 Vectum 版本实际捆绑的 Vector 版本可能不同，正式发布前应在目标实例上执行 `vector validate <config>`。
- 单次导入上限为 1 MiB；超出上限的配置无法在编辑器中打开。
- 构建产物主 JS 约 3.4 MB，首次加载需要下载完整文件；后续静态资源由浏览器缓存。
- 页面在 iframe 中运行。下载导出依赖宿主允许 `allow-downloads`；剪贴板写入被浏览器拒绝时，编辑器会提供手动复制回退。
- 配置不会自动持久化到服务器；刷新、关闭标签页或重新进入菜单前，请先导出需要保留的配置。
- 随包构建产物不包含 source map，不便于在浏览器中直接调试上游源码。

## 安装、升级与卸载

- **安装**：上传归档后由平台安装静态资源、创建 `HTML_PAGE` 菜单。
- **升级**：整体替换运行时 `html-page/com.coolxer.plugin.vectum.editor/` 目录；菜单通过稳定的 `type + params` 匹配键保留身份和角色授权。
- **卸载**：移除安装的静态资源和插件菜单。本插件不拥有 ClickHouse 表、MySQL 表、推送任务或托管 RAG 资源，因此不涉及服务端数据清理或回滚。
- 浏览器侧偏好和本地状态不会随插件卸载自动删除。

## 构建

在插件仓库目录执行：

```bash
./build.sh
```

产物为：

```text
com-coolxer-plugin-vectum-editor-1.0.0.tar.gz
```

构建脚本会校验 `index.json`、排除临时文件，并确认归档根目录直接包含 `index.json`。

## 来源与许可

静态页面来自 `vector-config-builder` 的生产构建产物。该项目从 Vectory 的独立设计器提取，上游 README 标注代码遵循 Apache-2.0；随包字体 Instrument Sans 使用 SIL Open Font License，许可见 `04_ui/html-page/vector-config-builder/fonts/OFL.txt`。本插件只做 Zenvis 静态资源托管和菜单集成。

## 版本历史

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 1.0.0 | 2026-12-11 | 初始版本；托管数据推送配置可视化编辑器静态站点，注册单个 `HTML_PAGE` 菜单，不包含 Meta、推送任务、动态 API、看板、MCP、RAG 或运行时 Skill |
