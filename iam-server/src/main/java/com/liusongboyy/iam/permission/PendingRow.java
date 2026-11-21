package com.liusongboyy.iam.permission;

import java.time.LocalDateTime;

/**
 * {@code iam_permission_pending} 的一行。
 *
 * <p>待审核的权限码。**单独一张表而不是主表加 status 列**：
 * 合并的话所有查询都要记得 {@code WHERE status = 'APPROVED'}，
 * 漏一次就把未审核的权限放进配置界面——而漏的代价是
 * "一个 bug 上报的垃圾码被授予了角色"。
 */
public record PendingRow(
        long id,
        String appCode,
        String code,
        String label,
        String kind,
        String parentCode,
        boolean sensitive,
        String status,
        LocalDateTime reportedAt
) {
}
