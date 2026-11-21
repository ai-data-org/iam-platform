-- =====================================================================
-- 阶段 3：权限上报
--
-- 目标：IAM 不再知道任何应用有哪些权限。应用启动时上报，IAM 存下来。
--
-- 之前的问题：PermissionCatalog.java 里躺着 27 条 ASK_ADMIN_* 常量，
-- 问数加一个管理页要在 IAM 改代码、重新发布 IAM。仓库拆开了，这个
-- 反向耦合反而更刺眼。
-- =====================================================================

-- ── 权限项定义 ──
-- 从 PermissionCatalog 的代码常量搬到这里。
CREATE TABLE IF NOT EXISTS `iam_permission` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `tenant_id`   VARCHAR(32)  NOT NULL DEFAULT 't_default',
  `app_code`    VARCHAR(32)  NOT NULL COMMENT '所属应用，从 code 前缀推',
  `code`        VARCHAR(128) NOT NULL COMMENT '完整权限码，如 ask.admin.models',
  `label`       VARCHAR(64)  NOT NULL,
  `kind`        VARCHAR(16)  NOT NULL COMMENT 'MODULE/PAGE/ACTION/DATA',
  `parent_code` VARCHAR(128) NULL COMMENT '显式给，不从 code 推导',
  `sensitive`   TINYINT(1)   NOT NULL DEFAULT 0,
  `sort_no`     INT          NOT NULL DEFAULT 0,
  -- 非空 = 已下线。**不删除**：角色上还挂着它，直接删会让权限静默消失
  `retired_at`  DATETIME     NULL,
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_iam_permission_code` (`tenant_id`, `code`),
  KEY `idx_iam_permission_app` (`tenant_id`, `app_code`, `retired_at`),
  KEY `idx_iam_permission_parent` (`tenant_id`, `parent_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='权限项定义';

-- ── 待审核的权限码 ──
-- **单独一张表，不在主表加 status 列。** 合并的话所有查询都要记得
-- WHERE status='APPROVED'，漏一次就把未审核的权限放进配置界面——
-- 而漏的代价是"一个 bug 上报的垃圾码被授予了角色"。
CREATE TABLE IF NOT EXISTS `iam_permission_pending` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `tenant_id`   VARCHAR(32)  NOT NULL DEFAULT 't_default',
  `app_code`    VARCHAR(32)  NOT NULL,
  `code`        VARCHAR(128) NOT NULL,
  `label`       VARCHAR(64)  NOT NULL,
  `kind`        VARCHAR(16)  NOT NULL,
  `parent_code` VARCHAR(128) NULL,
  `sensitive`   TINYINT(1)   NOT NULL DEFAULT 0,
  `status`      VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED',
  `reported_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `reviewed_at` DATETIME     NULL,
  `reviewed_by` VARCHAR(64)  NULL,
  PRIMARY KEY (`id`),
  -- 同一个码允许有历史记录（APPROVED / REJECTED 各一条），但 PENDING 只能有一条
  UNIQUE KEY `uk_pending_code_status` (`tenant_id`, `code`, `status`),
  KEY `idx_pending_status` (`tenant_id`, `status`, `reported_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='待审核的权限码';

-- ── 应用的令牌上报时间 ──
-- 管理台要显示"最后上报时间"，用来判断应用是否还在上报。
ALTER TABLE `iam_app`
  ADD COLUMN `last_report_at` DATETIME NULL COMMENT '最后一次权限上报时间' AFTER `owner`;
