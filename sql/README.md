# IAM 建库脚本

**按文件名数字顺序执行。** 编号不连续是历史原因（中间有脚本被删或合并），
不要按"补齐编号"去重排——那些编号在问数仓库的提交历史里被引用过。

```bash
mysql -uroot -p < sql/01-schema.sql
mysql -uroot -p chatdata_iam < sql/02-seed-dev.sql
# …依此类推
```

## 每个脚本做什么

| 脚本 | 内容 | 生产是否要跑 |
|---|---|---|
| `01-schema.sql` | 13 张表：用户、组织、角色、权限、OAuth 记录 | ✅ 必须 |
| `02-seed-dev.sql` | 开发用的租户与初始管理员 | ⚠️ 仅开发 |
| `07-role-permission.sql` | 角色的功能权限（`iam_role_permission`） | ✅ 必须 |
| `08-bootstrap.sql` | 内置超级管理员角色与基础权限码 | ✅ 必须 |
| `09-org-code-path.sql` | 组织的编码路径（业务库认 code 不认 id） | ✅ 必须 |
| `10-agent-grant.sql` | A2A 代理授权（`iam_agent_grant`） | 用到才跑 |
| `11-embed-client.sql` | 嵌入式宿主：宿主与助理的授权关系 | 用到才跑 |
| `12-embed-demo-client.sql` | 演示宿主客户端 | ❌ 仅开发 |
| `13-channel-identity-scope.sql` | 渠道自查身份的 scope | 用到才跑 |
| `14-iam-app.sql` | 应用注册表 `iam_app`（平台视角） | ✅ 必须 |
| `15-iam-app-no-client.sql` | 允许 `iam_app.client_id` 为空（平台本体不走 OAuth 客户端） | ✅ 必须 |
| `16-permission-reporting.sql` | `iam_permission` / `iam_permission_pending`：权限上报与审核 | ✅ 必须 |
| `17-permission-seed.sql` | 把既有权限码灌进 `iam_permission`（迁移用一次性） | ⚠️ 迁移期 |
| `18-role-permission-app-code.sql` | 角色权限按应用归拢 | ✅ 必须 |
| `19-app-nav.sql` | `iam_app.nav_json`：应用上报管理页导航 | ✅ 必须 |
| `20-app-entry.sql` | `iam_app.entry_url`：用户从哪进入应用（顶栏「进入应用」用它） | ✅ 必须 |
| `21-legacy-client-ids.sql` | 内置客户端 id 从问数时代的名字改成平台自己的名字 | ⚠️ 可选（见脚本内说明） |

## 表清单

```
iam_tenant                  租户（当前只有 t_default）
iam_user                    用户
iam_org                     组织（物化路径 path / code_path）
iam_user_org                用户-组织（多对多，兼岗）
iam_role                    角色
iam_user_role               用户-角色
iam_role_permission         角色的功能权限
iam_agent_grant             A2A 代理授权
iam_embed_client_assistant  宿主客户端可问的助理
iam_app                     接入的应用（应用编码、入口地址、导航）
iam_permission              权限项定义（由应用上报 → 审核生效）
iam_permission_pending      待审核的权限项
iam_audit_log               管理操作审计
oauth2_registered_client    OAuth 客户端（Spring 官方表）
oauth2_authorization        授权记录（不透明令牌存在这里）
oauth2_authorization_consent 授权同意
```

## 密钥不在这里

`oauth2_registered_client` 的客户端由 `AuthorizationServerConfig.seedClients`
在**首次启动**时创建，密钥从环境变量读。脚本里不该出现明文密钥——
写进去的密钥会进 git，而 git 里的密钥永远算泄露过。

`12-embed-demo-client.sql` 是唯一例外：它是本地演示用的，密钥固定且已标明。
**生产不要执行它。**
