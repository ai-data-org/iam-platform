package com.liusongboyy.iam.permission;

import java.util.Locale;

/**
 * 权限项的类型。
 *
 * <p>与 {@code PermissionCatalog.Kind} 的区别：那个是**代码里的定义**，
 * 这个是**上报上来的声明**。拆开是因为前者在阶段 3 之后会逐步消失
 * （权限项搬进库），而后者是上报协议的契约，会长期存在。
 */
public enum PermissionKind {

    /** 分组节点。**不可勾选**——勾一个分组没有语义，只会让配置界面多一行噪音。 */
    MODULE,

    /** 页面级权限。 */
    PAGE,

    /** 按钮 / 接口 / tab。 */
    ACTION,

    /** 数据范围权限（阶段 4 用）。 */
    DATA;

    public boolean selectable() {
        return this != MODULE;
    }

    /**
     * 解析，不合法时给一句能指导行动的话。
     *
     * <p>不返回 Optional 让调用方自己拼消息：那样每个调用点都会写一遍
     * 「不认识的 kind」，措辞迟早不一致。
     */
    public static PermissionKind parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("kind 不能为空");
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "不支持的 kind：" + raw + "（可选：MODULE, PAGE, ACTION, DATA）");
        }
    }
}
