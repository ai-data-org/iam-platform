-- =====================================================================
-- 应用注册（阶段 2）
--
-- 解决的问题：接入一个新应用要手写 SQL 往 oauth2_registered_client 插一行，
-- 其中 client_settings / token_settings 是两坨 Jackson 序列化后的 JSON——
-- 手写必然出错，而且错了不报错，只是令牌换不出来。
--
-- 为什么不能只用 oauth2_registered_client：
-- 那张是 Spring Authorization Server 的表，字段是**协议视角**的
-- （grant type、scope、redirect uri），回答不了「这个应用叫什么、
-- 启没启用、归谁管」。所以多一张 iam_app 存业务视角，一一对应但不合并。
--
-- 合并的代价：以后想加「应用负责人」「应用图标」这类字段时，
-- 要往一张 OAuth 标准表里塞业务字段——那会让升级 Spring 变得危险。
-- =====================================================================

CREATE TABLE IF NOT EXISTS `iam_app` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `tenant_id`   VARCHAR(32)  NOT NULL DEFAULT 't_default',
  -- 权限码前缀，创建后**不可改**：改了等于该应用所有已分配的权限全部失效，
  -- 而且失效得很安静（角色上还挂着旧码，应用报的是新码）
  `app_code`    VARCHAR(32)  NOT NULL COMMENT '权限码前缀，如 ask / qa；创建后不可改',
  `name`        VARCHAR(64)  NOT NULL COMMENT '显示名，可改',
  `description` VARCHAR(255) NULL,
  -- 应用类型决定展开成哪些 grant type。不让管理员直接选 grant type：
  -- urn:chatdata:params:oauth:grant-type:embed 这种串没人记得住，
  -- 而它背后的语义是「我要嵌问数」
  `app_type`    VARCHAR(16)  NOT NULL COMMENT 'WEB_APP/SERVICE/CHANNEL/EMBED_HOST/AGENT',
  `client_id`   VARCHAR(100) NOT NULL COMMENT '对应 oauth2_registered_client.client_id',
  `enabled`     TINYINT(1)   NOT NULL DEFAULT 1,
  `owner`       VARCHAR(64)  NULL COMMENT '负责人 username',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_iam_app_code` (`tenant_id`, `app_code`),
  -- **不是 UNIQUE**：一个客户端可以服务多个应用。
  -- 实测踩到：问数与 IAM 管理台共用 chatdata-web-bff 这一个 BFF 客户端，
  -- 而它们是两个应用（两套权限码、两套管理页）。加唯一键会让第二个应用
  -- 插不进去——而且 INSERT IGNORE 不报错，只是少一行
  KEY `idx_iam_app_client` (`client_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='接入的应用（平台视角）';

-- 已有权限码的应用：建一条记录，让管理台能看到它们、也让阶段 3 的上报有落点。
--
-- 用 INSERT IGNORE 让它可重复执行。
-- app_code 取自权限码前缀（iam_role_permission.code 的第一段），
-- 这是既有 33 条记录的既有事实：ask 27 条、iam 9 条。
INSERT IGNORE INTO `iam_app` (app_code, name, description, app_type, client_id, enabled)
VALUES
  ('iam', 'IAM 账号中心', '用户、组织、角色与权限的平台本体', 'WEB_APP', 'chatdata-web-bff', 1),
  ('ask', '问数', '自然语言问数：LLM 只产出结构化 DSL，SQL 由服务端渲染', 'WEB_APP', 'chatdata-web-bff', 1);
