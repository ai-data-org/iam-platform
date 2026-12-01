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
        /**
         * 用户从这里进入应用（如 {@code /app/ask}）。可为空 = 没有独立入口。
         *
         * <p>是**应用的属性**而不是平台的常量：IAM 不服务于某一个应用，
         * 顶栏硬编码一个入口会让别的接入方没有入口、而没接那个应用的部署上
         * 那个入口永远 404。
         */
        String entryUrl,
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
