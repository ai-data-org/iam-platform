package com.liusongboyy.iam.permission;

import java.util.List;

/**
 * IAM 自己的权限码常量，以及内置角色的标识。
 *
 * <h2>阶段 3 之后，这里不再是"权限目录"</h2>
 *
 * <p>以前这个类是**全部权限项的唯一来源**——包括问数的 27 条
 * {@code ASK_ADMIN_*} 常量。那时问数加一个管理页，要在 IAM 改代码、
 * 重新发布 IAM。仓库拆开了，这个反向耦合反而更刺眼。
 *
 * <p>现在权限项由应用上报，存在 {@code iam_permission} 表里，
 * 由 {@link PermissionTreeService} 读出来组装成树。
 *
 * <h2>那为什么还留 IAM 自己的码</h2>
 *
 * <p>因为 IAM 的权限项也是**上报进来的**，但它的上报方就是自己。
 * 保留常量是为了：
 *
 * <ul>
 *   <li>{@code @PreAuthorize("@perm.has('iam.users')")} 里的字符串有个出处</li>
 *   <li>IAM 自己的权限清单要能被 {@code sql/17-permission-seed.sql} 灌进库</li>
 * </ul>
 *
 * <p>换句话说：这些常量是 **IAM 作为"一个应用"的权限清单**，
 * 而不是"平台的全部权限"。问数的码在问数自己的仓库里。
 *
 * <h2>{@link Node} 与 {@link Kind} 保留</h2>
 *
 * <p>它们是权限树的形状，界面与 {@link PermissionTreeService} 都用它。
 * 与"权限码是什么"是两件事。
 */
public final class PermissionCatalog {

    // ── IAM 账号中心 ──
    public static final String IAM_USERS = "iam.users";
    public static final String IAM_USERS_WRITE = "iam.users.write";
    public static final String IAM_USERS_ROLES = "iam.users.roles";
    public static final String IAM_USERS_RESET_PASSWORD = "iam.users.resetPassword";
    public static final String IAM_ORGS = "iam.orgs";
    public static final String IAM_ORGS_WRITE = "iam.orgs.write";
    public static final String IAM_ROLES = "iam.roles";
    public static final String IAM_ROLES_WRITE = "iam.roles.write";
    public static final String IAM_ROLES_PERMISSIONS = "iam.roles.permissions";
    public static final String IAM_APPS = "iam.apps";
    public static final String IAM_APPS_WRITE = "iam.apps.write";
    /** 删除单独一个码：它不可逆，不该跟着"编辑"一起授予。 */
    public static final String IAM_APPS_DELETE = "iam.apps.delete";
    /** 权限审核：通过 / 拒绝应用上报的新权限码。 */
    public static final String IAM_PERMISSIONS_REVIEW = "iam.permissions.review";

    /**
     * 内置超管角色码。
     *
     * <p>持有它的用户**自动拥有全部权限**：不落 {@code iam_role_permission}、界面只读、
     * 不可停用。这样：
     *
     * <ul>
     *   <li>改错任何别的角色，都还有一条路进来</li>
     *   <li>不必再造一个"第五种角色"的概念</li>
     * </ul>
     *
     * <h2>为什么是独立的一个角色码，而不是复用 {@code chat2bi}</h2>
     *
     * <p>{@code chat2bi} 的名字是「问数管理台」，它在业务上指的是"能配数据源/语义域/助理"，
     * 把它同时当成"不能删的超级管理员"会让运维在角色列表里**认不出哪一个才是那道保险**。
     * 两者拆开之后语义各归其位：
     *
     * <table>
     *   <tr><th></th><th>{@code super_admin}</th><th>{@code chat2bi}</th></tr>
     *   <tr><td>权限</td><td>全部，代码展开</td><td>按配置，预置了管理台的码</td></tr>
     *   <tr><td>可否编辑</td><td>不可</td><td>可以</td></tr>
     *   <tr><td>可否停用</td><td>不可</td><td>可以</td></tr>
     *   <tr><td>用途</td><td>兜底（break-glass）</td><td>日常的管理台角色</td></tr>
     * </table>
     */
    public static final String BUILTIN_SUPER_ROLE = "super_admin";

    /** 内置超管的显示名。建角色时用它。 */
    public static final String BUILTIN_SUPER_ROLE_NAME = "超级管理员";

    /**
     * 曾经的超管角色码。
     *
     * <p>迁移用：{@code 08-bootstrap.sql} 会把持有它的用户一并授上
     * {@link #BUILTIN_SUPER_ROLE}，否则切换的那一刻现有管理员会被锁在门外。
     */
    public static final String LEGACY_SUPER_ROLE = "chat2bi";

    private PermissionCatalog() {
    }

    /** 节点类型。模块节点只用于分组，不可勾选。 */
    public enum Kind {
        MODULE,
        PAGE,
        ACTION
    }

    /**
     * 权限树的节点。
     *
     * @param code      权限码；模块节点也有码但不可选
     * @param label     显示名
     * @param kind      节点类型
     * @param sensitive 是否是"等于部分超管能力"的码。配置界面要单独提示
     * @param children  子节点
     */
    public record Node(String code, String label, Kind kind, boolean sensitive,
                       List<Node> children) {
        public Node {
            children = children == null ? List.of() : List.copyOf(children);
        }
    }
}
