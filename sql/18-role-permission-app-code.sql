-- =====================================================================
-- iam_role_permission 加 app_code
--
-- 为什么需要：管理台要按应用查角色（"这个应用下有哪些角色"），
-- 用 `code LIKE 'ask.%'` 是模糊匹配——`ask` 应用和 `askx` 应用会被混在一起。
--
-- 迁移分三步，因为 MySQL 不能在一条 ALTER 里既加列又回填再设 NOT NULL：
--   1. 加可空列
--   2. 从 code 前缀回填
--   3. 设 NOT NULL
-- =====================================================================

-- 1) 加列（可空）
SET @col_exists = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = 'chatdata_iam'
    AND TABLE_NAME = 'iam_role_permission'
    AND COLUMN_NAME = 'app_code'
);
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `iam_role_permission` ADD COLUMN `app_code` VARCHAR(32) NULL COMMENT ''所属应用，从 code 前缀推'' AFTER `role_id`',
  'SELECT ''app_code 已存在'' AS msg');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) 回填：取 code 的第一段
UPDATE `iam_role_permission`
SET `app_code` = SUBSTRING_INDEX(`code`, '.', 1)
WHERE `app_code` IS NULL;

-- 3) 设 NOT NULL
ALTER TABLE `iam_role_permission`
  MODIFY COLUMN `app_code` VARCHAR(32) NOT NULL COMMENT '所属应用，从 code 前缀推';

-- 4) 索引：按应用查角色
SET @idx_exists = (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = 'chatdata_iam'
    AND TABLE_NAME = 'iam_role_permission'
    AND INDEX_NAME = 'idx_role_permission_app'
);
SET @sql2 = IF(@idx_exists = 0,
  'ALTER TABLE `iam_role_permission` ADD KEY `idx_role_permission_app` (`app_code`, `code`)',
  'SELECT ''索引已存在'' AS msg');
PREPARE stmt2 FROM @sql2;
EXECUTE stmt2;
DEALLOCATE PREPARE stmt2;

-- 核对：按应用分组，以及有没有回填失败的
SELECT `app_code`, COUNT(*) AS total
FROM `iam_role_permission`
GROUP BY `app_code`
ORDER BY `app_code`;
