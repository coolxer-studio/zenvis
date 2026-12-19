# 文章与配图规范

## 目录与命名

文章统一放在：

```text
doc/11-文章分享/NN-<中文标题>.md
doc/11-文章分享/assets/NN/
```

- `NN` 为按发布时间升序分配的两位及以上序号（`01`、`02`…），同时作为文章稳定标识。
- `<中文标题>` 取文章 H1，去掉 ASCII 空格，不能包含空白或路径非法字符。
- 序号不得重复；新文章顺延取下一个序号。
- 所有文章图片必须位于该文章的 `assets/NN/` 目录，便于官网部署和公众号上传使用同一套资源。
- 发布日期写入 README 索引和正文，不再写入文件名。

## 分类与索引

`category` 只允许：

| 值 | 用途 |
| --- | --- |
| `product` | 产品介绍、功能说明、场景方案、客户案例 |
| `technical` | 技术原理、架构、开发实践、问题复盘 |
| `release` | 版本发布、升级说明、能力变更 |
| `other` | 活动、团队、公告及其他内容 |

`tags` 使用逗号分隔，建议 2–5 个短标签。

`doc/11-文章分享/README.md` 使用以下索引区，按日期倒序维护：

```markdown
<!-- articles:start -->
- 2026-12-13 · **版本发布** · [ZenVis 1.1.6.alpha 版本发布](12-ZenVis1.1.6.alpha版本发布.md) · `版本发布, 插件`
<!-- articles:end -->
```

`doc/_sidebar.md` 只需保留一个栏目入口：

```markdown
- [文章分享](/11-文章分享/README.md)
```

## 文章结构

按内容类型调整，但保持以下基本顺序：

1. 一个明确的 H1 标题。
2. 2–4 段导读，说明文章解决什么问题、面向谁。
3. 根据主题拆分的 2–6 个主体章节。
4. 与事实相符的图片、表格、代码或操作步骤。
5. 结尾给出下一步行动，例如阅读文档、试用演示、查看版本说明或参与讨论。

写作要求：

- 默认使用中文，技术名词保持项目中的实际写法。
- 先给结论，再解释机制和操作细节。
- 不虚构客户、指标、性能数据、兼容范围或平台能力。
- 版本发布稿必须保留版本说明中的全部实质条目，可重新分组和润色，但不得省略功能、修复、优化和工程变更。
- 引用外部资料时给出可点击的 HTTPS 链接，不使用无法核验的二手描述。
- 代码、命令、路径和字段名使用反引号。
- 技术文章优先使用真实代码、现有截图、Mermaid 或 SVG 图；不要用生成图替代架构图、流程图或真实界面。

## 隐藏元数据

在文章末尾添加 HTML 注释。Docsify 不会显示该块，脚本会解析并移除它后生成公众号正文：

```html
<!-- zenvis-wechat
title: ZenVis 1.1.6.alpha 版本发布
category: release
tags: 版本发布, 插件, 平台能力
author: ZenVis 团队
digest: 本次发布聚焦插件生态、平台能力、稳定性与工程发布。
cover: assets/12/cover.png
content_source_url: https://zenvis.coolxer.com/#/11-文章分享/12-ZenVis1.1.6.alpha%E7%89%88%E6%9C%AC%E5%8F%91%E5%B8%83
need_open_comment: 0
only_fans_can_comment: 0
-->
```

字段规则：

| 字段 | 必填 | 规则 |
| --- | --- | --- |
| `title` | 否 | 缺省取第一个 H1；公众号标题最多 32 字，必要时单独写短标题 |
| `category` | 是 | `product`、`technical`、`release` 或 `other` |
| `tags` | 否 | 逗号分隔，写入官网索引 |
| `author` | 否 | 默认 `ZenVis 团队`，最多 16 字 |
| `digest` | 否 | 缺省取第一段；最多 128 字 |
| `cover` | 是 | 相对文章目录的封面路径，必须在 `assets/<序号>/` 下 |
| `content_source_url` | 否 | 缺省指向官网文章地址 |
| `need_open_comment` | 否 | `0` 或 `1`，默认 `0` |
| `only_fans_can_comment` | 否 | `0` 或 `1`，默认 `0` |

未知字段、未知分类、越界图片路径和重复字段都会使 `prepare` 失败。

## 配图规则

每篇文章至少需要：

- 一张 2.35:1 封面，建议 940×400 或同比例更大尺寸；
- 一张 16:9 正文主题图，放在导读之后或第一个主体章节之前。

图片保存示例：

```text
assets/<序号>/cover.png
assets/<序号>/hero.png
assets/<序号>/section-plugin-ecosystem.png
```

自动生成图片时使用以下品牌色：

- 主色 `#2f5ee5`
- 科技强调 `#0f9fa3`
- 页面背景 `#f2f5fa`
- 主文字 `#15233a`

生成提示应包含：

```text
Use case: ...
Asset type: WeChat article cover / in-article hero
Primary request: <article theme>
Style/medium: clean enterprise data-analysis visual, modern, restrained
Composition/framing: 2.35:1 wide banner / 16:9 landscape, usable negative space
Color palette: #2f5ee5, #0f9fa3, #f2f5fa, #15233a
Constraints: no text, no logo, no watermark, no fake product UI, no screenshots
Avoid: sci-fi clutter, unreadable labels, invented dashboards
```

生成后必须实际查看图片。出现乱码文字、虚假界面、错误图表、明显品牌偏差或与文章主题无关时重新生成或换用事实图片。

公众号正文图片单张不得超过 1 MB，封面不得超过 10 MB，只支持 JPG/PNG。PNG 生成图过大时，使用本机图像工具压缩或转为高质量 JPG，然后重新执行 `prepare`。

## 三种素材模式

### 已有稿件

- 先通读用户稿件，保留核心观点、事实和语气。
- 只补齐标题层级、导读、图片、元数据和索引。
- 用户明确要求保留原文时，不做大幅改写。

### 主题、提纲或参考资料

- 从用户材料中提取主题、目标读者、核心问题和可用事实。
- 缺少关键事实时先提问，不自行补造。
- 外部链接只使用可访问、可核验的 HTTPS 来源。
- 技术文章应回到仓库代码和文档核对行为。

### 版本发布

- 完整读取 `doc/10-版本发布/<version>.md`。
- 开头说明版本主题和适用读者，再按“版本重点、新增能力、问题修复、优化与体验、文档与工程、其他”组织。
- 删除 commit hash、内部任务编号和无法对用户解释的噪声。
- 保留所有实质变更；可以合并重复条目，但不能悄悄删除。
- 在结尾链接回完整版本说明。

