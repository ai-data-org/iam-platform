-- =====================================================================
-- 迁移：把 PermissionCatalog 里的权限项灌进 iam_permission
--
-- 这些是**既有事实**——iam_role_permission 里已经有 31 条记录在用它们。
-- 不灌的话，PermissionCatalog 改成读库之后配置界面会显示"未配置"，
-- 而角色上明明配着。
--
-- 用 INSERT ... ON DUPLICATE KEY UPDATE 而不是 INSERT IGNORE：
-- 重跑时要能把 label/kind/sensitive 的修正同步进去，否则改了一次文案
-- 就得手动去库里改。
-- =====================================================================

INSERT INTO `iam_permission`
  (`app_code`, `code`, `label`, `kind`, `parent_code`, `sensitive`, `sort_no`)
VALUES
  ('iam', 'iam', 'IAM 账号中心', 'MODULE', NULL, 0, 0),
  ('iam', 'iam.users', '用户管理', 'PAGE', 'iam', 0, 1),
  ('iam', 'iam.users.write', '新增 / 编辑用户', 'ACTION', 'iam.users', 0, 2),
  ('iam', 'iam.users.roles', '分配角色', 'ACTION', 'iam.users', 1, 3),
  ('iam', 'iam.users.resetPassword', '重置密码', 'ACTION', 'iam.users', 1, 4),
  ('iam', 'iam.orgs', '组织管理', 'PAGE', 'iam', 0, 5),
  ('iam', 'iam.orgs.write', '新增 / 编辑组织', 'ACTION', 'iam.orgs', 0, 6),
  ('iam', 'iam.roles', '角色管理', 'PAGE', 'iam', 0, 7),
  ('iam', 'iam.roles.write', '新增 / 编辑角色', 'ACTION', 'iam.roles', 0, 8),
  ('iam', 'iam.roles.permissions', '配置功能权限', 'ACTION', 'iam.roles', 1, 9),
  ('iam', 'iam.apps', '应用管理', 'PAGE', 'iam', 0, 10),
  ('iam', 'iam.apps.write', '新建 / 编辑 / 重置密钥', 'ACTION', 'iam.apps', 1, 11),
  ('iam', 'iam.apps.delete', '删除应用', 'ACTION', 'iam.apps', 1, 12),
  ('iam', 'iam.permissions.review', '权限审核', 'ACTION', 'iam.apps', 1, 13),
  ('ask', 'ask.admin', '问数管理台', 'MODULE', NULL, 0, 14),
  ('ask', 'ask.admin.datasources', '数据源', 'PAGE', 'ask.admin', 0, 15),
  ('ask', 'ask.admin.datasources.write', '新增 / 编辑数据源', 'ACTION', 'ask.admin.datasources', 0, 16),
  ('ask', 'ask.admin.datasources.delete', '删除数据源', 'ACTION', 'ask.admin.datasources', 0, 17),
  ('ask', 'ask.admin.datasources.test', '测试连接', 'ACTION', 'ask.admin.datasources', 1, 18),
  ('ask', 'ask.admin.models', '模型', 'PAGE', 'ask.admin', 0, 19),
  ('ask', 'ask.admin.models.write', '新增 / 编辑 / 启停', 'ACTION', 'ask.admin.models', 0, 20),
  ('ask', 'ask.admin.models.test', '测试连通性', 'ACTION', 'ask.admin.models', 1, 21),
  ('ask', 'ask.admin.domains', '语义域', 'PAGE', 'ask.admin', 0, 22),
  ('ask', 'ask.admin.domains.write', '新增 / 编辑语义域', 'ACTION', 'ask.admin.domains', 0, 23),
  ('ask', 'ask.admin.domains.delete', '删除语义域', 'ACTION', 'ask.admin.domains', 0, 24),
  ('ask', 'ask.admin.domains.tables', '注册表 / 术语 / 主题 / 关联', 'ACTION', 'ask.admin.domains', 0, 25),
  ('ask', 'ask.admin.assistants', '助理', 'PAGE', 'ask.admin', 0, 26),
  ('ask', 'ask.admin.assistants.write', '新增 / 编辑助理', 'ACTION', 'ask.admin.assistants', 0, 27),
  ('ask', 'ask.admin.assistants.delete', '删除助理', 'ACTION', 'ask.admin.assistants', 0, 28),
  ('ask', 'ask.admin.feedback', '反馈审核', 'PAGE', 'ask.admin', 0, 29),
  ('ask', 'ask.admin.feedback.review', '通过 / 拒绝', 'ACTION', 'ask.admin.feedback', 0, 30),
  ('ask', 'ask.ui', '问数页', 'MODULE', NULL, 0, 31),
  ('ask', 'ask.ui.charts', '图表形态切换', 'ACTION', 'ask.ui', 0, 32),
  ('ask', 'ask.ui.feedback', '反馈（有帮助 / 答得不对）', 'ACTION', 'ask.ui', 0, 33),
  ('ask', 'ask.ui.feedback.correct', '提交修正 SQL', 'ACTION', 'ask.ui.feedback', 0, 34)
ON DUPLICATE KEY UPDATE
  `label`       = VALUES(`label`),
  `kind`        = VALUES(`kind`),
  `parent_code` = VALUES(`parent_code`),
  `sensitive`   = VALUES(`sensitive`),
  `sort_no`     = VALUES(`sort_no`);

-- 核对：应按应用分组
SELECT `app_code`, COUNT(*) AS total,
       SUM(`kind` = 'MODULE') AS modules,
       SUM(`kind` = 'PAGE') AS pages,
       SUM(`kind` = 'ACTION') AS actions
FROM `iam_permission`
WHERE `retired_at` IS NULL
GROUP BY `app_code`;
