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
            String owner,
            /**
             * 用户从这里进入应用，站内路径（如 {@code /app/ask}）。可空。
             *
             * <p>加它是因为 IAM 顶栏曾经硬编码一个「去问数」——那是拆分期的遗留。
             * 现在入口是**应用的属性**：没有它，新接入的应用在 IAM 里没有入口；
             * 有了它，管理台能列出「你能进的系统」而不需要知道任何具体应用。
             */
            String entryUrl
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
            List<String> scopes,
            /**
             * 入口地址。{@code null} = 不改；空串 = 清空（该应用没有独立入口）。
             * 与其他「空则不改」的字段不同，这里必须能表达"清空"——
             * 一个应用从有入口变成没有入口是合法状态。
             */
            String entryUrl
    ) {
    }

    /** 删除确认。输入 app_code 才能删，防手滑。 */
    public record AppDelete(String confirmCode) {
    }

    /** 停用 / 启用。 */
    public record AppEnabled(boolean enabled) {
    }

    /**
     * 权限上报。
     *
     * <p><b>{@code appCode} 不在 body 里</b>——从路径取。两处都写会出现
     * "body 说是 a、路径说是 b"的歧义，那时信谁都是猜。
     *
     * @param appVersion  上报方的版本号，只用于排障（"这次上报是哪个版本发的"）
     * @param permissions 全量清单。**不是增量**——增量语义没法表达"删除了一个码"
     */
    public record PermissionReport(String appVersion, List<PermissionItem> permissions,
                                   /*
                                    * 管理页导航。**可选**：没有管理页的应用不上报。
                                    *
                                    * 与权限一起上报而不是单独一个接口——两者是同一份代码的
                                    * 产物（router.ts 里一页管理页同时声明了 path 与 permission）。
                                    * 分开就要发两次请求、处理两个失败态，而且第二份迟早会漏报。
                                    */
                                   com.liusongboyy.iam.nav.NavReport nav) {
    }

    /**
     * 一个权限项。
     *
     * @param parent 显式给，不从 code 推导：{@code ask.ui.feedback.correct}
     *               的父级可能是 {@code ask.ui.feedback} 也可能是 {@code ask.ui}，
     *               只有应用自己知道。推导错了权限树会显示错乱，而错乱不报错
     */
    public record PermissionItem(
            String code,
            String label,
            String kind,
            String parent,
            /*
             * 用包装类型而不是 boolean：JSON 里不传这个字段时，
             * 原始类型会抛 "Cannot map null into type boolean"——
             * 而 sensitive 是个可选字段，绝大多数权限都不敏感。
             * 让调用方必须显式写 false 是无意义的负担。
             */
            Boolean sensitive
    ) {
        public boolean sensitiveOrFalse() {
            return Boolean.TRUE.equals(sensitive);
        }
    }
}
