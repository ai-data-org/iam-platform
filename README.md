# IAM Platform

统一的用户 / 组织 / 角色 / 权限平台。任何应用接进来，就能用同一套账号体系。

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

```bash
# 建库
mysql -uroot -p < sql/01-schema.sql
mysql -uroot -p chatdata_iam < sql/02-seed-dev.sql

# 必需的环境变量（密钥都不设默认值）
export IAM_BFF_SECRET=<32位随机串>
export IAM_RESOURCE_SECRET=<32位随机串>
export IAM_CHANNEL_SECRET=<32位随机串>
export IAM_MESH_SECRET=<32位随机串>

# 前端
cd iam-console && npm install && npm run build && cd ..

# 构建与启动
mvn -DskipTests package
java -jar iam-server/target/iam-server-0.1.0-SNAPSHOT.jar
```

管理台：`http://127.0.0.1:9000/iam/app/`

### 为什么前端产物提交进仓库

`iam-server/src/main/resources/static/iam/app/` 是 `npm run build` 的产物，
但它**进 git**：这样只拿后端也能起服务，不必为了跑一个接口先装 node。

代价是每次改前端都要记得重新 build 并一起提交——CI 里会校验两者是否同步。

## 接入一个应用

1. 在 IAM 注册客户端（拿 `client_id` / `client_secret`）
2. 应用引 `iam-client`
3. 配三个值：`iam.base-url`、`iam.client-id`、`iam.client-secret`

```java
// 资源服务器：把不透明令牌换成主体
@Bean
OpaqueTokenIntrospector introspector(StringRedisTemplate redis) {
    return new IamIntrospector("http://iam:9000", redis, Duration.ofSeconds(30));
}
```

## 现状

**阶段 1 完成**：已从问数项目物理拆分出来，独立构建、独立发布。

后续：
- 阶段 2 应用注册（管理台建应用，自动建 OAuth client）
- 阶段 3 权限上报（应用启动时上报权限清单，IAM 审核后生效）
- 阶段 4 数据范围 API（`GET /iam/data-scope`）
- 阶段 5 管理台合并（导航元数据上报 + 按应用分区的导航壳）
