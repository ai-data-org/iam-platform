package com.liusongboyy.iam.app;

import java.time.LocalDateTime;

/**
 * {@code iam_app} 的一行（**库里真实存在的记录**）。
 *
 * <p>字段必须与 {@link AppMapper} 的查询列一一对应：MyBatis 的构造器自动映射
 * 按**参数个数**匹配，多一个少一个都会在运行时抛
 * {@code Constructor auto-mapping failed}。实测踩到过——所以这里只有表里的列。
 *
 * <p>展示层还要的 {@code builtin} / {@code roleCount} 放在 {@link AppView}：
 * 它们不是这一行的属性（前者由 service 判断，后者要再查一次）。
 */
public record AppRow(
        long id,
        String appCode,
        String name,
        String description,
        String appType,
        /** 可为空：平台本体（IAM 自己）不走 OAuth 客户端接入。 */
        String clientId,
        boolean enabled,
        String owner,
        LocalDateTime createdAt,
        /**
         * 应用上报的管理页导航（原始 JSON）。
         *
         * <p>可为空：没上报过导航的应用。**存储的是应用上报的原样内容**，
         * 不含 {@code appCode}——那样应用改自己的编码不影响存储。
         */
        String navJson
) {
    public AppType type() {
        return AppType.parse(appType);
    }
}
