# 本地启动

## 前提

| 依赖 | 说明 |
|---|---|
| JDK 21 | `java -version` 必须是 21。本机默认可能是 8，注意 `JAVA_HOME` |
| Maven 3.9+ | |
| MySQL 8 | 一个库存身份数据 |
| Redis | 会话、令牌存储、内省缓存 |

## 1. 配置

```bash
cp .env.example .env
# 改数据库地址与密码。四个 IAM_*_SECRET 可以留空——不配就跳过对应客户端
set -a; . ./.env; set +a
```

`IAM_ISSUER` 必须与**浏览器实际访问的地址**一致。本地就是
`http://127.0.0.1:9000`；如果换端口或走反代，这里也要改，否则令牌的
issuer 校验会失败（表现为登录后立刻又被踢回登录页）。

## 2. 建库

```bash
mysql -h127.0.0.1 -P3306 -uroot -p \
  -e "CREATE DATABASE IF NOT EXISTS chatdata_iam DEFAULT CHARSET utf8mb4"
```

然后**按文件名数字顺序**执行 `sql/` 下的脚本。本地直接全跑即可：

```bash
for f in sql/*.sql; do
  mysql -h127.0.0.1 -P3306 -uroot -p chatdata_iam < "$f"
done
```

编号不连续是历史原因（中间有脚本被删或合并），**不要按"补齐编号"去重排**——
那些编号在问数仓库的提交历史里被引用过。每个脚本做什么、生产要不要跑，
见 [sql/README.md](../sql/README.md)。

> `02-seed-dev.sql` 会建 `admin` / `admin123`，**仅限本地**。
> 生产只跑 `01-schema.sql` + 必跑项 + `08-bootstrap.sql`，
> 再用 `bootstrap-admin` profile 建第一个管理员。

`08-bootstrap.sql` 最后会打印一份核对报告。**确认「超级管理员持有者数」>= 1**——
为 0 的话没人能进管理台。

## 3. 前端

**不用改前端就不需要这一步。** 管理台产物已提交在
`iam-server/src/main/resources/static/iam/app/`，clone 下来就能起。

改了 `iam-console/` 才需要：

```bash
cd iam-console && npm install && npm run build && cd ..
```

产物会直接写进 `iam-server/src/main/resources/static/iam/app/`，记得一起提交。

## 4. 构建与启动

```bash
mvn -DskipTests package
java -jar iam-server/target/iam-server-*-SNAPSHOT.jar
```

管理台：<http://127.0.0.1:9000/iam/app/>

## 常见问题

### 启动报“表不存在”
建库脚本没跑全。`sql/` 下的脚本都要跑，尤其是 `14-iam-app.sql` 之后的——
应用的注册表、权限上报、导航都在里面。

### 登录成功但下一个请求又未登录
`IAM_ISSUER` 与实际访问地址不一致，或与网关在同一主机时 Cookie 名字冲突。
IAM 的会话 Cookie 固定叫 `IAM_SESSION`，接入方要用不同的名字。

### 内置客户端没出现
`IAM_*_SECRET` 为空时对应客户端会跳过。在 `.env` 里补上再重启。
