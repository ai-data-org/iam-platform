package com.liusongboyy.iam.nav;

import java.util.List;
import java.util.Set;

/**
 * 一个管理页导航项。
 *
 * <p>与前端 {@code router.ts} 的 {@code AdminPage} 一一对应——因为两者
 * 描述的是同一件事："这一页在哪、进去需要什么权限"。
 *
 * <p><b>为什么不是平铺的导航列表</b>：问数有 8 个管理页，合并后是 13 个。
 * 平铺看不出哪些属于哪个系统，所以有 {@link NavSection} 这一层。
 *
 * @param path 浏览器里真实会访问的完整路径（含 {@code /app} 前缀）。
 *             <b>不是应用内部的路由路径</b>：IAM 渲染的是 {@code <a href>}，
 *             它不知道也不该知道各应用怎么部署
 * @param permission    单个权限码。与 {@code anyPermission} 二选一
 * @param anyPermission 任一即可。用于"两个角色都该看到"的页面
 *                      （如问数的 token 用量：管模型的人要看，只有域权限的人也要看）
 */
public record NavItem(
        String label,
        String path,
        String permission,
        List<String> anyPermission
) {
    public NavItem {
        anyPermission = anyPermission == null ? List.of() : List.copyOf(anyPermission);
    }

    /**
     * 这个主体能不能看到这一项。
     *
     * <p><b>与前端 {@code pageAllowed} 同一判据。</b>两处不一致的表现是
     * "导航里看得见、点进去被弹回"——那是最让人困惑的一种失败。
     */
    public boolean visibleTo(Set<String> granted) {
        if (anyPermission != null && !anyPermission.isEmpty()) {
            return anyPermission.stream().anyMatch(granted::contains);
        }
        return permission != null && granted.contains(permission);
    }

    /**
     * 这一项依赖的全部权限码。
     *
     * <p>上报校验用：导航项指向一个不存在的码时它**永远不显示**，
     * 而管理员会以为"这个应用没有那个页面"。
     */
    public List<String> allCodes() {
        if (anyPermission != null && !anyPermission.isEmpty()) {
            return anyPermission;
        }
        return permission == null ? List.of() : List.of(permission);
    }
}
