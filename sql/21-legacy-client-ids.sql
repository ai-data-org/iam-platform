-- =====================================================================
-- 内置客户端默认 id 从「问数时代」改成平台自己的名字
--
-- 以前默认：chatdata-web-bff / ask-resource-server / channel-bot / agent-mesh
-- 现在默认：iam-bff / iam-directory / iam-channel / iam-agent-mesh
--
-- 为什么改：一个独立 IAM 平台用下游应用的名字命名自己的默认客户端，会让
-- 管理员在应用页看到一堆不认识的东西（"问数资源服务器"到底是什么？），
-- 也让"换一个部署"变成要改代码。
--
-- ⚠️ 这一步**不是必须的**。两条路都行：
--
--   A. 不改库：在环境变量里沿用旧名字
--        IAM_BFF_ID=chatdata-web-bff
--        IAM_RESOURCE_ID=ask-resource-server
--        IAM_CHANNEL_ID=channel-bot
--        IAM_MESH_ID=agent-mesh
--      既有客户端原地不动，接入方也不用改配置。**推荐先走这条**。
--
--   B. 改库：把 id 换成新名字（本脚本）。**接入方必须同步改它们的配置**，
--      否则换令牌会得到 invalid_client——而那个错误看不出是"我们这边改名了"。
--
-- 只有在确实要统一命名时才跑本脚本。跑之前确认：
--   1. 接入方（网关、渠道机器人、agent）都在你手上，能配合改配置
--   2. 先备份 oauth2_registered_client
-- =====================================================================

-- oauth2_registered_client 的主键是内部的 id，client_id 只是唯一列，
-- 所以改 client_id 不会破坏已签发的授权记录（它们按内部 id 关联）。
UPDATE `oauth2_registered_client`
   SET `client_id` = 'iam-bff'
 WHERE `client_id` = 'chatdata-web-bff';

UPDATE `oauth2_registered_client`
   SET `client_id` = 'iam-directory'
 WHERE `client_id` = 'ask-resource-server';

UPDATE `oauth2_registered_client`
   SET `client_id` = 'iam-channel'
 WHERE `client_id` = 'channel-bot';

UPDATE `oauth2_registered_client`
   SET `client_id` = 'iam-agent-mesh'
 WHERE `client_id` = 'agent-mesh';

-- 已经登记在 iam_app 里的引用也要跟着改（否则应用会显示"客户端不存在"）
UPDATE `iam_app` SET `client_id` = 'iam-bff'       WHERE `client_id` = 'chatdata-web-bff';
UPDATE `iam_app` SET `client_id` = 'iam-directory' WHERE `client_id` = 'ask-resource-server';
UPDATE `iam_app` SET `client_id` = 'iam-channel'   WHERE `client_id` = 'channel-bot';
UPDATE `iam_app` SET `client_id` = 'iam-agent-mesh' WHERE `client_id` = 'agent-mesh';

SELECT client_id, client_name FROM `oauth2_registered_client` ORDER BY client_id;
