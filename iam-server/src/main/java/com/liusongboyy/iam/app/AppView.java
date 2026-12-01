package com.liusongboyy.iam.app;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理台看到的一个应用。
 *
 * <p>与 {@link AppRow} 的区别是多了几类**派生**字段：
 *
 * <ul>
 *   <li>{@code builtin}：是否由 {@code seedClients} 建的内置客户端。
 *       内置的不可编辑、不可删除，但**必须可见**——
 *       看不见的客户端是最危险的那种</li>
 *   <li>{@code roleCount}：该应用下已配置的角色数。要单独查，不在 {@code iam_app} 表里</li>
 *   <li>{@code redirectUri} / {@code scopes}：存在 {@code oauth2_registered_client} 里，
 *       要单独查。编辑弹窗要预填它们，否则管理员看不到现在的配置</li>
 * </ul>
 *
 * <p>拆成两个类型不是为了"分层好看"：{@link AppRow} 直接被 MyBatis 的构造器
 * 映射填充，多一个字段就会在运行时炸；而这些派生字段恰恰不该出现在
 * 那条 SQL 里。
 *
 * @param redirectUri 回调地址。类型不需要时为空串；一个应用只配一个，
 *                    所以这里取第一个而不是列表——多个回调地址是协议层的能力，
 *                    管理台目前不暴露（真需要时再改，现在暴露只会让人误配）
 * @param scopes      该客户端能申请的 scope
 */
public record AppView(
        long id,
        String appCode,
        String name,
        String description,
        /**
         * 用户从这里进入应用（如 {@code /app/ask}）。可为空 = 没有独立入口。
         *
         * <p>管理台据此渲染「进入应用」的链接；为空时不显示链接，
         * 而不是给一个指向 404 的按钮。
         */
        String entryUrl,
        AppType appType,
        /** 可为空：平台本体（IAM 自己）不走 OAuth 客户端接入。 */
        String clientId,
        boolean enabled,
        String owner,
        LocalDateTime createdAt,
        boolean builtin,
        long roleCount,
        String redirectUri,
        List<String> scopes
) {
    public AppView {
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
    }

    /**
     * 从库里的一行 + 客户端配置组装。
     *
     * @param client 可能为 null（客户端被手工删了）——那时回调地址与 scope 都是空
     */
    static AppView of(AppRow row, long roleCount,
                      org.springframework.security.oauth2.server.authorization.client
                              .RegisteredClient client) {
        String redirect = "";
        List<String> scopes = List.of();
        if (client != null) {
            redirect = client.getRedirectUris().stream().findFirst().orElse("");
            scopes = List.copyOf(client.getScopes());
        }
        return new AppView(row.id(), row.appCode(), row.name(), row.description(),
                row.entryUrl(), row.type(), row.clientId(), row.enabled(), row.owner(),
                row.createdAt(), false, roleCount, redirect, scopes);
    }

    /** 内置客户端：没有 iam_app 记录，配置直接来自客户端。 */
    static AppView builtin(long id, String name, String description, AppType type,
                           String clientId, boolean enabled,
                           org.springframework.security.oauth2.server.authorization.client
                                   .RegisteredClient client) {
        String redirect = client.getRedirectUris().stream().findFirst().orElse("");
        // 内置客户端没有 iam_app 记录，也就没有入口地址——它们不是给人点的页面
        return new AppView(id, "—", name, description, null, type, clientId, enabled,
                null, null, true, 0, redirect, List.copyOf(client.getScopes()));
    }
}
