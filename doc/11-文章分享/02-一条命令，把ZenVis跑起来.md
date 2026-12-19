> ZENVIS 产品解读 · 02

# 一条命令，把 ZenVis 跑起来

**从部署到第一个数据闭环，一次不写代码的配置体验**

![在这里插入图片描述](assets/02/01.png)

上一篇文章聊了 ZenVis 的核心理念：把企业数据分析从「写代码的项目」，变成「做配置的工作」。

但再好的框架，装不起来都是空谈。

这篇文章只做一件事：从一条命令开始，把 ZenVis 跑起来，完成第一次登录，再走通一个最小数据闭环。

### 01｜先选部署方式：三种环境，同一个 ZenVis

ZenVis 支持三种部署方式，功能完全一致，区别只在运维方式。

- **在线一键部署**：适合单机和测试环境。一条 curl 命令，从依赖检查、代码拉取到容器启动和健康检查，全部交给脚本。
- **Docker Compose + zenvisctl**：适合自有服务器和内网环境。凭据、环境体检和启动分成三步，版本与配置都掌握在自己手里。
- **Kubernetes / Helm**：适合生产集群。用 Helm Chart 管理发布，支持滚动升级和多副本。

第一次上手，最省心的路径是在线一键部署。

![在这里插入图片描述](assets/02/02.png)

### 02｜最快路径：一条命令，等到 9/9 健康

在单机或测试机上，复制下面这条命令：

```bash
curl -fsSL https://gitee.com/coolxer-studio/zenvis/raw/feature/1.1.5.alpha/quick-deploy.sh | bash
```

示例版本以仓库当前发布为准。

脚本会自动做五件事：

1. 检查 Docker 与 Docker Compose 是否就绪。
2. 按需拉取 ZenVis 项目代码。
3. 识别 CPU 架构，匹配 amd64 或 arm64 镜像。
4. 启动全部容器。
5. 等待健康检查通过，再输出 Web 地址和初始凭据。

这一步最值得注意的，不是「容器启动了」，而是「服务能用了」。

看到 `9/9` 服务健康，打开终端给出的地址，ZenVis 就已经可以登录。

![在这里插入图片描述](assets/02/03.png)

### 03｜标准部署：三条 zenvisctl 命令

如果要部署到自己的服务器，使用项目里的 `zenvisctl`：

```bash
./zenvisctl compose init
./zenvisctl compose doctor
./zenvisctl compose up
```

三步顺序不要乱：

- **compose init**：为数据库、API、MCP、Vectum 和内置账号生成独立随机凭据。
- **compose doctor**：检查端口占用、依赖缺失和环境冲突，把问题提前暴露出来。
- **compose up**：启动全部服务，进入可访问状态。

启动后只需要记住 Web 管理端口 `11000`。本机访问 `http://localhost:11000`，从其他电脑访问则换成服务器 IP。

其余服务默认只监听本机，不需要单独对外开放。

![在这里插入图片描述](assets/02/04.png)

### 04｜第一次登录：四步走通最小闭环

第一次进入后台，先修改初始密码，然后做一个最小体验闭环：

1. **登录改密**：用初始化时生成的账号登录，第一时间修改密码。
2. **建一个 Meta**：定义一个实体和三五个属性，发布。
3. **推一批数据**：创建推送任务，把数据绑定到这个 Meta。
4. **全局检索**：按条件查询，筛选、排序和趋势分析直接可用。

Meta 发布之后，ClickHouse 存储结构和查询接口会自动就位。整个过程没有写一行代码。

这就是「配置驱动」最直观的体感：先描述数据，再发布配置，然后直接使用结果。

![在这里插入图片描述](assets/02/05.png)

### 05｜企业落地必备：账号、权限、审计

第一次进入后台，顺便把企业最关心的三件事交代清楚。

- **账号体系**：支持多账号和两个内置账号，初始化时为每个环境独立生成凭据。
- **角色权限**：不同角色看到不同的菜单和数据范围。给业务团队开账号之前，先规划好权限边界。
- **审计日志**：谁在什么时候做了什么操作，都有记录。

这三项开箱即用，不需要额外部署组件。

![在这里插入图片描述](assets/02/06.png)

### 06｜升级与回滚：固定版本，保留退路

升级时不要覆盖现有目录。先切换到目标版本，再执行固定版本升级：

```bash
git fetch origin feature/1.1.5.alpha
git switch feature/1.1.5.alpha
./zenvisctl compose upgrade --version 1.1.5.alpha
```

升级过程会先做一致性冷备，再拉取镜像、启动服务并等待健康检查。

如果失败，终端会给出这次备份的 ID。用同一个 ID 填两次确认，就能回到升级前：

```bash
./zenvisctl compose rollback \
  --backup <backup-id> \
  --confirm <backup-id>
```

Kubernetes 环境用的是同一条主线：指定版本，再指定外部备份引用。

![在这里插入图片描述](assets/02/07.png)

### 写在最后

到这里，一个能用的 ZenVis 就在你手上了。

部署只是起点。真正决定后续效率的，是那个一经发布，存储结构和查询接口就自动就位的 Meta。

下一篇文章，我们把 ZenVis 的地基讲透：元数据配置与全局检索。

![在这里插入图片描述](assets/02/08.png)

**项目官网**

[zenvis.coolxer.com](https://link.juejin.cn?target=https%3A%2F%2Fzenvis.coolxer.com "https://zenvis.coolxer.com")

**开源仓库**

[github.com/coolxer-stu…](https://link.juejin.cn?target=https%3A%2F%2Fgithub.com%2Fcoolxer-studio%2Fzenvis "https://github.com/coolxer-studio/zenvis")

**开源协议**

Apache-2.0

<!-- zenvis-wechat
title: 一条命令，把 ZenVis 跑起来
category: product
tags: ZenVis, 部署, Docker, Kubernetes
author: ZenVis 团队
digest: 从部署到第一个数据闭环，一次不写代码的配置体验
cover: assets/02/01.png
content_source_url: https://juejin.cn/post/7707909890028388395
need_open_comment: 0
only_fans_can_comment: 0
-->
