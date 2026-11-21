package com.liusongboyy.iam.permission;

import java.time.LocalDateTime;

/**
 * {@code iam_permission} 的一行。
 *
 * <p>字段必须与 Mapper 的查询列一一对应：MyBatis 的构造器自动映射按
 * **参数个数**匹配，多一个少一个都会在运行时抛
 * {@code Constructor auto-mapping failed}。阶段 2 踩过这个坑。
 *
 * @param parentCode 显式给，不从 code 推导——`ask.ui.feedback.correct`
 *                   的父级只有应用自己知道
 * @param retiredAt  非空 = 已下线。**不删除**：角色上还挂着它
 */
public record PermissionRow(
        long id,
        String appCode,
        String code,
        String label,
        String kind,
        String parentCode,
        boolean sensitive,
        int sortNo,
        LocalDateTime retiredAt
) {
    public PermissionKind kindEnum() {
        return PermissionKind.parse(kind);
    }

    public boolean retired() {
        return retiredAt != null;
    }
}
