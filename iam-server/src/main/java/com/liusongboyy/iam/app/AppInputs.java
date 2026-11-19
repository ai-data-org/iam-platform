package com.liusongboyy.iam.app;

import java.util.List;

/**
 * 应用注册的入参。
 *
 * <p>与 {@code AdminInputs} 分开而不是加进去：那个类已经承载了用户/组织/角色
 * 三块，再塞应用会让它变成"什么都有"的杂物间。
 */
public final class AppInputs {

    private AppInputs() {
    }

    /**
     * 新建应用。
     *
     * @param appCode     权限码前缀。**创建后不可改**——改了等于该应用所有
     *                    已分配的权限全部失效，而且失效得很安静
     * @param appType     {@code AppType} 的名字。填错时错误消息里会列出可选项
     * @param clientId    不填时用 {@code <appCode>-app}
     * @param redirectUri 只有需要回调的类型（Web / 嵌入宿主）必填
     * @param scopes      不填时用类型默认值
     */
    public record AppCreate(
            String appCode,
            String name,
            String description,
            String appType,
            String clientId,
            String redirectUri,
            List<String> scopes,
            String owner
    ) {
    }

    /**
     * 编辑。
     *
     * <p><b>没有 {@code appCode} 与 {@code clientId}</b>：
     *
     * <ul>
     *   <li>{@code appCode} 是权限码前缀，改了等于该应用所有已分配的权限静默失效</li>
     *   <li>{@code clientId} 已在接入方配置里写死，改了对方立刻换不到令牌，
     *       而且错误是 {@code invalid_client}——看不出是"我们这边改名了"</li>
     * </ul>
     *
     * <p>其余字段都可以改。为 null 表示"不改"，与空串（表示清空）分开。
     *
     * @param appType     {@code AppType} 的名字。改了会重建客户端的 grant types
     * @param redirectUri 回调地址。类型不需要时传空串即可
     * @param scopes      scope 列表。为 null 表示沿用当前的
     */
    public record AppUpdate(
            String name,
            String description,
            Boolean enabled,
            String owner,
            String appType,
            String redirectUri,
            List<String> scopes
    ) {
    }

    /** 删除确认。输入 app_code 才能删，防手滑。 */
    public record AppDelete(String confirmCode) {
    }

    /** 停用 / 启用。 */
    public record AppEnabled(boolean enabled) {
    }
}
