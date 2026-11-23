-- =====================================================================
-- 阶段 5：管理台合并——应用上报自己的管理页导航
--
-- 导航项与权限码一起上报：两者是同一份代码的产物（router.ts 里一页管理页
-- 同时声明了 path 与 permission）。分成两个接口就要发两次请求、
-- 处理两个失败态，而且第二份迟早会漏报。
--
-- 为什么是一个 JSON 列而不是建表：
-- 导航是**一篇文档**，永远是「整个读出来渲染」，没有「按 item 查」的需求。
-- 建表要么拆成 section / item 两层，要么把 section_label 在每行重复——
-- 两种都比一个 JSON 列复杂。
-- =====================================================================

SET @col_exists = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = 'chatdata_iam'
    AND TABLE_NAME = 'iam_app'
    AND COLUMN_NAME = 'nav_json'
);
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `iam_app` ADD COLUMN `nav_json` JSON NULL COMMENT ''管理页导航，应用上报。结构见 AdminNavService'' AFTER `last_report_at`',
  'SELECT ''nav_json 已存在'' AS msg');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SELECT app_code, IF(nav_json IS NULL, '(未上报)', '已上报') AS nav FROM `iam_app` ORDER BY id;
