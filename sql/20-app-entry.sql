-- =====================================================================
-- 应用入口地址：IAM 从「只认问数」变成「任何应用都能接进来」
--
-- 之前 IAM 顶栏写死一个「去问数」指向 /app/ask。那是拆分期的遗留：
-- IAM 现在不服务于某一个应用，硬编码一个入口会让
--   · 别的应用接进来之后没有入口（数据质量的用户只能自己记地址）
--   · 没接问数的部署上，「去问数」永远 404
--
-- 正确的模型：入口是**应用自己的一项属性**，跟名称、类型一样在注册时填。
-- 管理台据此列出「你能进的系统」，不再需要知道任何具体应用。
--
-- 为什么是 entry_url 而不是「导航透传」：导航是**管理页**清单（阶段 5），
-- 回答"这个人能进哪些管理页"；入口回答"这个应用从哪进"。两者受众不同——
-- 普通用户没有管理权限，但仍需要从 IAM 进应用。
-- =====================================================================

SET @col_exists = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'iam_app'
    AND COLUMN_NAME = 'entry_url'
);
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `iam_app` ADD COLUMN `entry_url` VARCHAR(512) NULL COMMENT ''用户从这里进入应用，如 /app/ask；为空表示无独立入口'' AFTER `description`',
  'SELECT ''entry_url 已存在'' AS msg');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 既有应用补上入口。这是**当前部署的既有事实**，不是平台内置的默认值——
-- 新应用在管理台注册时自己填。
--
-- 只补问数：`guard` 虽然在实际部署里跑着，但从没有脚本把它插进 iam_app，
-- 给它写一条 UPDATE 只会静默影响 0 行（看起来像"补了"）。真的接了的话，
-- 在管理台的应用页把入口填上即可，那才是这条链路该走的方向。
UPDATE `iam_app` SET `entry_url` = '/app/ask' WHERE `app_code` = 'ask' AND `entry_url` IS NULL;

SELECT app_code, name, IFNULL(entry_url, '(无入口)') AS entry FROM `iam_app` ORDER BY id;
