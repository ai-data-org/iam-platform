-- =====================================================================
-- iam_app.client_id 允许为空
--
-- 起因：建 iam_app 时把「IAM 账号中心」也登记成了一条应用，并给它挂了
-- chatdata-web-bff。那是建模错误——IAM 管理台用的是**自己的会话登录**
-- （POST /iam/auth/login 建 SESSION），根本不经过 OAuth 客户端。
--
-- 后果实测到了：改「问数」应用的 Scope，会把 chatdata-web-bff 的 scope
-- 一起改掉，而它同时服务网关；两个应用共用一条客户端，界面上看不出来。
--
-- 正确的模型：
--   · iam  —— 平台本体，不通过 OAuth 客户端接入，client_id 为空
--   · ask  —— 通过 chatdata-web-bff 接入
--   · 数据质量等后续应用 —— 各建各的客户端
--
-- 为什么不是「给 IAM 也建一个客户端」：它不发起授权码流程，建了就是
-- 一条永远不会被使用的记录，而"配了但没用"比"没配"更容易误导人。
-- =====================================================================

ALTER TABLE `iam_app`
  MODIFY COLUMN `client_id` VARCHAR(100) NULL
    COMMENT '对应 oauth2_registered_client.client_id；平台本体为空（不走 OAuth 客户端接入）';

-- 清掉 IAM 自己的 client_id：它不需要，而且会与问数抢同一个客户端
UPDATE `iam_app` SET client_id = NULL WHERE `app_code` = 'iam';

SELECT app_code, name, app_type, IFNULL(client_id, '(无客户端)') AS client
FROM `iam_app` ORDER BY id;
