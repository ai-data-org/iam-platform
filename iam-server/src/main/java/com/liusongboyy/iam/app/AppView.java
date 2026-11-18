package com.liusongboyy.iam.app;

import java.time.LocalDateTime;

/**
 * 管理台看到的一个应用。
 *
 * <p>与 {@link AppRow} 的区别是多了两个**派生**字段：
 *
 * <ul>
 *   <li>{@code builtin}：是否由 {@code seedClients} 建的内置客户端。
 *       内置的不可编辑、不可删除，但**必须可见**——
 *       看不见的客户端是最危险的那种</li>
 *   <li>{@code roleCount}：该应用下已配置的角色数。要单独查，不在 {@code iam_app} 表里</li>
 * </ul>
 *
 * <p>拆成两个类型不是为了"分层好看"：{@link AppRow} 直接被 MyBatis 的构造器
 * 映射填充，多一个字段就会在运行时炸；而这两个派生字段恰恰不该出现在
 * 那条 SQL 里。
 */
public record AppView(
        long id,
        String appCode,
        String name,
        String description,
        AppType appType,
        String clientId,
        boolean enabled,
        String owner,
        LocalDateTime createdAt,
        boolean builtin,
        long roleCount
) {
    /** 从库里的一行 + 派生信息组装。 */
    static AppView of(AppRow row, long roleCount) {
        return new AppView(row.id(), row.appCode(), row.name(), row.description(),
                row.type(), row.clientId(), row.enabled(), row.owner(),
                row.createdAt(), false, roleCount);
    }
}
