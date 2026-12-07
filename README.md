# IAM Platform

统一的用户 / 组织 / 角色 / 权限平台。任何应用接进来，就能用同一套账号体系。

> **这套系统由三个仓库组成**：本仓库是**账号与组织权限**；
> 问数在 [chatdata-agent](https://github.com/liusongboyy/chatdata-agent)；
> 数据质量监控在 [guarddata-agent](https://github.com/liusongboyy/guarddata-agent)。
> 从 [ai-data-platform](https://github.com/liusongboyy/ai-data-platform) 开始看全景。
>
> **本仓库是整个体系的根**：另外两个都依赖这里的 `iam-client`，得先把它装进本地
> Maven 仓库（`mvn -DskipTests install -pl iam-client -am`）。

## 为什么做这个

现有的开源 IAM（Keycloak、Casdoor、Zitadel）在「认证 + 功能权限」上已经做到极致。
在这个赛道上再做一个没有意义，也没必要——那些能力可以**对接**。

**差异点只有一个，但很硬**：

> **组织层级的数据权限**。

数据权限强依赖客户的组织架构和具体业务的关系，很少有一个通用设计能完全覆盖。
而这个平台已经有：

| 能力 | 通用 IAM |
|---|---|
| 组织物化路径（`/1/100/110/`） | Keycloak 有 Group，无路径语义 |
| 编码路径（业务库认 code 不认 id） | 无 |
| 行级规则 + 动态变量 | 无 |
| 列级脱敏 | 无 |
| 兼岗（多组织，取并集） | 无 |
| 外部身份绑定（飞书 / 钉钉 / 企微） | Casdoor 有同步，无绑定语义 |

所以定位是：**不做通用 IAM，做带组织数据权限的统一权限平台**。
认证能力保持 OAuth 2.1 + 不透明令牌，需要 SAML / LDAP 时对接 Keycloak 或 Casdoor。

## 模块

```
iam-platform/
├── iam-server/    服务本体。OAuth 2.1 授权服务器 + 管理接口
├── iam-client/    接入方 SDK。内省令牌、读角色/用户目录
├── iam-console/   管理台前端（Vue 3）
└── sql/           建库脚本
```

**`iam-client` 只依赖 Spring 的公开 API**，不依赖 `iam-server` 的任何内部类型。
接入方不该因为 IAM 改了内部结构就要重新编译。

## 快速开始

需要 **Java 21**、**Maven 3.9+**、**MySQL 8**、**Redis**。

```bash
# 1) 配置
cp .env.example .env          # 填数据库密码；四个 IAM_*_SECRET 可留空
set -a; . ./.env; set +a

# 2) 建库（库名默认 chatdata_iam，可用 IAM_DB 改）
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS chatdata_iam DEFAULT CHARSET utf8mb4"
mysql -uroot -p chatdata_iam < sql/01-schema.sql
mysql -uroot -p chatdata_iam < sql/02-seed-dev.sql   # 建 admin / admin123（仅本地）
mysql -uroot -p chatdata_iam < sql/07-role-permission.sql
mysql -uroot -p chatdata_iam < sql/08-bootstrap.sql  # 内置超管与基础权限码

# 3) 构建与启动
mvn -DskipTests package
java -jar iam-server/target/iam-server-*-SNAPSHOT.jar
```

管理台：<http://127.0.0.1:9000/iam/app/>，默认账号 `admin` / `admin123`。

> **只起 IAM 时不用改前端。** 管理台产物已经提交在
> `iam-server/src/main/resources/static/iam/app/`，clone 下来就能起。
> 改了 `iam-console/` 才需要 `cd iam-console && npm install && npm run build`。

> 建库脚本的完整清单与「生产该跑哪些」见 [sql/README.md](sql/README.md)。
> `02-seed-dev.sql` 里有固定密码，**生产不要执行**——生产初始化走
> `08-bootstrap.sql` + `bootstrap-admin` profile。

**详细步骤见 [docs/local-dev.md](docs/local-dev.md)。**

### 内置客户端是可选的

下面这四个环境变量对应的客户端由启动时创建，**不配就跳过，平台照常启动**：

| 环境变量 | 客户端 | 用途 |
|---|---|---|
| `IAM_BFF_SECRET` | `iam-bff` | 浏览器授权码流程的会话载体（BFF 模式） |
| `IAM_RESOURCE_SECRET` | `iam-directory` | 只读目录服务：读角色 / 用户目录 |
| `IAM_CHANNEL_SECRET` | `iam-channel` | IM 渠道：换「代表已绑定用户」的令牌 |
| `IAM_MESH_SECRET` | `iam-agent-mesh` | A2A agent：换「被代理用户」的令牌 |

它们**不是接入的应用**，管理台里单独列在「应用」页下方。id 可用
`IAM_BFF_ID` 等覆盖；沿用问数时代旧名字的部署见 `sql/21-legacy-client-ids.sql`。

### 为什么前端产物提交进仓库

`iam-server/src/main/resources/static/iam/app/` 是 `npm run build` 的产物，
但它**进 git**：这样只拿后端也能起服务，不必为了跑一个接口先装 node。

代价是每次改前端都要记得重新 build 并一起提交。
CI 会校验产物是否完整（`index.html` 引用的资源都在）——删掉产物是最常见的
「本地跑得通、clone 下来白屏」原因，这条能拦住它。

## 接入一个应用

**IAM 不内置任何应用。** 问数、数据质量、以后任何系统，接入方式完全一样。

1. **建应用**：管理台「应用」页新建，填应用编码（权限码前缀，创建后不可改）、
   类型、回调地址、**入口地址**（用户从哪进入你的应用，如 `/app/order`；
   没有页面可进的服务间客户端留空）。
   响应里的 `client_secret` **只出现这一次**。
2. **引 SDK**：`iam-client` 只依赖 Spring 公开 API，不依赖 `iam-server` 内部类型。
3. **配三个值**：`iam.base-url`、`iam.client-id`、`iam-client-secret`。
4. **上报权限与导航**（可选但推荐）：应用启动时调 `IamPermissionReporter`，
   把自己的权限清单 + 管理页导航推给 IAM，审核后即可在「角色」页勾选。

```java
// 资源服务器：把不透明令牌换成主体
@Bean
OpaqueTokenIntrospector introspector(StringRedisTemplate redis) {
    return new IamIntrospector("http://iam:9000", redis, Duration.ofSeconds(30));
}
```

### 入口地址的作用

`iam_app.entry_url` 决定 IAM 顶栏的「进入应用」里出现什么。用户登录 IAM 后，
从这里进入他有权使用的各个系统——**顶栏不写死任何一个应用的地址**，
清单完全由已注册应用驱动。没有填入口地址的应用（服务间调用、渠道）不会出现，
因为它们不是给人点进去的页面。

### scope 由你填，IAM 不替你猜

新建应用时 Scope 留空，这个客户端就申请不到任何 scope。这是刻意的：
IAM 是独立平台，它不知道你的业务有哪些 scope。把某个具体应用的 scope
当默认值，等于让每个新接入方凭空拿到一份用不到的权限。
需要读 IAM 自己的角色/用户目录时填 `iam.principal`。

## 现状

已完成：

- 阶段 1 物理拆分：独立构建、独立发布
- 阶段 2 应用注册：管理台建应用，自动建 OAuth 客户端
- 阶段 3 权限上报：应用启动时上报权限清单，IAM 审核后生效
- 阶段 5 导航上报：应用上报管理页导航，IAM 按权限过滤后合并
- 应用入口：每个应用自带入口地址，IAM 顶栏「进入应用」由此驱动

未完成：

- 阶段 4 数据范围 API（`GET /iam/data-scope`）

## 许可

[Apache License 2.0](LICENSE)
