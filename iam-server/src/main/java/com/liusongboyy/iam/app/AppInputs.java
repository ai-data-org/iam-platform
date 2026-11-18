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
     * <p><b>没有 {@code appCode}</b>：它是权限码前缀，不可改。
     * 也不含回调地址与 scope——改那些会立刻影响正在跑的授权流程，
     * 而"改个显示名"不该有那种副作用。
     *
     * @param enabled 为 null 表示不改
     */
    public record AppUpdate(
            String name,
            String description,
            Boolean enabled,
            String owner
    ) {
    }

    /** 删除确认。输入 app_code 才能删，防手滑。 */
    public record AppDelete(String confirmCode) {
    }

    /** 停用 / 启用。 */
    public record AppEnabled(boolean enabled) {
    }
}
