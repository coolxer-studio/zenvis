# Meta 元数据编辑器

## 概述

Meta 元数据编辑器是一个**纯前端静态 HTML 插件**，用于在浏览器中查看、编辑、校验与导出 ZenVis Meta 元数据配置。

它面向 Meta JSON 的日常维护场景：把配置文件粘贴或拖入工作区后，可以在「配置视图」直接编辑原始 JSON，也可以切换到飞书表格风格的「可视化视图」，用工作簿方式维护实体、字段、操作符与完整字段契约。

插件不调用 ZenVis 后端 API、不写入服务端 Meta 工作区，也不采集任何业务数据。解析、校验、撤销历史与导出全部在浏览器内完成。

## 插件信息

| 项目 | 值 |
|------|-----|
| 插件名称 | Meta 元数据编辑器 |
| 包名 | `com.coolxer.plugin.metaeditor` |
| 版本 | 1.0.0 |
| 作者 | CoolXer |
| 图标 | `icon.png`（100×100 PNG） |
| 页面类型 | 静态 HTML 页面 |
| 运行时路径 | `/zenvis/html-page/com.coolxer.plugin.metaeditor/meta-editor/index.html` |

## 能力概览

| 能力 | 说明 |
|------|------|
| 多文件工作区 | 一次导入多个 `.json` 文件，以文件页签切换；支持粘贴、选择文件、拖放与新建 |
| 双视图编辑 | 配置视图直接编辑 JSON；可视化视图使用飞书式电子表格编辑 |
| 无损字段保留 | 未识别字段不会被静默丢弃，会保留在对象中并在导出时写回 |
| 实时校验 | 基于随包发布的 Meta Schema 与语义规则，按错误、警告分组展示 |
| 安全修复 | 只执行后端已有的确定性规范化，且必须显式点击，不在导入时自动改写 |
| 工作簿编辑 | 粘性表头/首列、列宽调整、列显隐、筛选排序、行选择、行内编辑、键盘导航、TSV 矩形粘贴 |
| 完整字段抽屉 | 覆盖 `mapping`、`enums`、`display_type`、`link_template`、`link_condition`、`retrieval_type` 等 Schema 字段 |
| 操作符管理 | 新增、改名、删除、引用统计与默认操作符补齐；仍被引用的操作符禁止删除 |
| 撤销重做 | 每个文件独立历史，最多保留 100 步；批量粘贴合并为一次撤销 |
| 本地持久化 | 工作区与列宽/列显隐自动保存在浏览器 `localStorage` |
| 导出 | 复制当前 JSON、下载当前文件、导出全部文件为 ZIP |
| 界面 | 固定飞书式浅色主题 |

## 目录结构

```text
zenvis-plugin-meta-editor/
├── build.conf
├── build.sh
├── build.ps1
├── web-src/                         # Vue 3 + TypeScript + Vite 源码
│   ├── src/
│   ├── tests/
│   └── scripts/generate-icon.mjs
└── plugin-meta-editor/
    ├── index.json
    ├── icon.png
    ├── README.md
    ├── 00_doc/
    ├── 01_meta/.gitkeep
    ├── 02_push-task/config.json
    ├── 03_api/.gitkeep
    ├── 04_ui/html-page/meta-editor/   # 构建产物
    ├── 05_dashboard/config.json
    ├── 06_menu/config.json
    ├── 07_mcp/config.json
    ├── 08_rag/config.json
    └── 09_skill/.gitkeep
```

本插件不定义 Meta 实体、不创建 ClickHouse 表、不注册推送任务、动态 API、看板、MCP、RAG 或 AI Skill。对应目录使用空数组或 `.gitkeep` 占位。

## 菜单

`06_menu/config.json` 注册单个 `HTML_PAGE` 菜单：

| 菜单项 | 类型 | 路由参数 |
|--------|------|----------|
| Meta 元数据编辑器 | `HTML_PAGE` | `/zenvis/html-page/com.coolxer.plugin.metaeditor/meta-editor/index.html` |

菜单只创建入口，不会自动授权角色。安装完成后需在「角色权限」中为相应角色分配该菜单。

## 构建与测试

环境要求：Node.js 20+、npm。

```bash
cd zenvis-plugin/zenvis-plugin-meta-editor/web-src
npm ci
npm test
npm run build

cd ..
./build.sh
```

`build.sh` 会检查前端工程、静态页面、`00_doc`–`09_skill` 目录完整性、100×100 且 ≤40 KB 的图标、是否混入源码/源码映射/依赖目录/旧归档，并输出：

```text
com-coolxer-plugin-metaeditor-1.0.0.tar.gz
```

Windows 可使用 `build.ps1`。仅重建已有前端产物时可设置 `SKIP_WEB_BUILD=1 ./build.sh`。

前端构建输出到 `plugin-meta-editor/04_ui/html-page/meta-editor/`，资源使用相对路径，可直接部署在 `/zenvis/html-page/<package_name>/meta-editor/` 子目录。

## 视图与编辑规则

### 配置视图

- 使用 CodeMirror 6，提供行号、代码折叠、搜索、JSON 高亮与语法定位。
- 合法 JSON 会实时更新可视化模型；语法有误时保留文本草稿并显示行列错误。
- JSON 未通过语法校验时禁止切换到可视化视图，避免丢失内容。
- 切换回配置视图时会提示：可视化保存已按 2 空格缩进规范化 JSON。

### 可视化视图

- 左侧按实体、全部字段与操作符导航，并显示错误数量。
- 属性表格默认列：字段名、物理列名、展示名、类型、默认展示、必填、可复制、检索类型、操作符、说明、状态。
- 多实体文件可切换实体或查看全部字段；「全部字段」视图可直接修改字段所属实体。
- 支持新增、插入、复制、删除、上下移动字段，以及 Excel/飞书表格 TSV 多单元格粘贴。
- 字段设置抽屉覆盖完整 Schema 字段；实体设置覆盖 `label`、`name`、`description`、`table_name`、`sort_column`、`auto_create` 与 TTL，`data_source` 固定为 `clickhouse`。

### 未识别字段

导入时不会静默丢弃未识别字段。它们保存在对象内部，导出时原样写回；字段抽屉会单独展示未识别字段内容。若 Schema 禁止额外字段，本地校验会给出 `additionalProperties` 诊断。

## 校验与安全修复

本地校验覆盖：

- 已发布 Meta Schema：顶层结构、必填字段、类型、标识符、表名、ClickHouse 类型、引擎表达式、`search_type`、TTL、链接模板与条件；
- 语义规则：保留字段、实体/字段/操作符引用、重复名称与 ID、排序键、TTL 列类型；
- 工作区跨文件检查：重复实体、重复目标表、重复实体/字段 ID。

「应用安全修复」只执行确定性规范化，例如补齐数组、`data_source`、缺失目标表、`auto_create`、默认展示、默认操作符与类型推断。它不会强制添加数据库前缀，必须由用户显式触发，导入过程不会静默改写。

> 本地校验基于随包发布的 Schema 快照，不能替代服务端对当前线上 Meta 工作区的最终校验。安装、升级或平台契约变更后，应以服务端校验结果为准。

## 数据、存储与安全边界

- 页面内置 CSP：`default-src 'self'`、`connect-src 'none'`、`object-src 'none'`；不发起外部网络请求，不加载外部字体或脚本。
- 所有导入内容按纯文本处理，通过 Vue 文本插值渲染，不执行 HTML、脚本或链接。
- 单文件软限制 20 MB，最多同时打开 50 个文件；超出时给出提示。
- 工作区自动保存到以下键：

| 键 | 内容 |
|----|------|
| `zenvis.meta-editor.workspace.v1` | 文件文本、活动文件、列宽、列显隐 |

浏览器本地存储空间不足时，页面会提示及时导出；当前修改仍保留在内存中。

## 安装、升级与卸载

### 安装

1. 执行 `./build.sh` 生成归档；
2. 在平台「插件管理」中上传归档；
3. 启用插件并为角色分配「Meta 元数据编辑器」菜单。

### 升级

修改 `index.json` 版本并重新构建上传。浏览器中的工作区键名保持稳定，升级后仍可恢复；如数据结构发生不兼容变更，应提升 `workspace` 键的版本后缀。

### 卸载

卸载会移除平台托管的静态资源与菜单，不会清理浏览器 `localStorage`。如需彻底清除，请在浏览器开发者工具中删除 `zenvis.meta-editor.*` 键。

## 已知限制

- 仅支持 ZenVis Meta JSON，不支持 YAML、AMIS 或推送任务配置。
- 不合并线上 Meta 工作区，不做服务端保存；最终写入由用户通过 ZenVis 现有流程完成。
- Schema 快照随插件版本发布，平台 Schema 更新后需同步 `web-src/src/domain/meta-schema.json` 并重新发布。
- 浏览器 `localStorage` 容量有限，大文件建议直接下载或导出 ZIP，不要长期依赖自动保存。

## 开发说明

- 契约 Schema 来源：`deploy/open_config/web_config/schema/meta_schema.json`。
- 单元测试包含 Schema SHA-256 指纹检查；Schema 更新时必须同步更新测试中的指纹。
- 重新生成图标：

```bash
cd web-src
node scripts/generate-icon.mjs
```

## 版本历史

| 版本 | 说明 |
|------|------|
| 1.0.0 | 首个版本：多文件工作区、配置/可视化双视图、本地校验、安全修复、撤销重做与导出 |

