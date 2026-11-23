package com.liusongboyy.iam.nav;

import com.liusongboyy.iam.common.Result;
import com.liusongboyy.iam.permission.EffectivePermissionResolver;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 当前用户可见的合并导航。
 *
 * <h2>为什么是"登录即可"而不是某个权限码</h2>
 *
 * <p>这个接口返回的是<strong>"你能进哪些页面"</strong>——按定义就是
 * 因人而异的。加一个权限码只会变成"有权限的人才能看到自己有哪些权限"，
 * 那是循环定义。
 *
 * <h2>过滤在服务端</h2>
 *
 * <p>前端拿到的就是"能进的"，不需要自己再过滤一遍。这让
 * 「导航里有的」与「点进去能进的」用的是同一份判据——两者不一致的表现是
 * "菜单里看得见，点进去被弹回"，那是最让人困惑的一种失败。
 *
 * <p>注意：<b>前端的路由守卫仍然保留自己的判据</b>。两者不是冗余——
 * 导航决定"看不看得见"，守卫决定"进不进得去"。只靠导航的话，
 * 用户手输 URL 就绕过了。
 */
@RestController
public class AdminNavController {

    private final AdminNavService nav;
    private final EffectivePermissionResolver permissions;

    public AdminNavController(AdminNavService nav, EffectivePermissionResolver permissions) {
        this.nav = nav;
        this.permissions = permissions;
    }

    /**
     * @return 按应用分组、已按权限过滤的导航。
     *         无可用页面时返回空数组而不是 403——
     *         "什么都进不去"是正常状态（新用户还没分角色），不是错误
     */
    @GetMapping("/iam/admin/nav")
    public ResponseEntity<Result<List<NavSection>>> nav(Authentication auth) {
        if (auth == null || auth.getName() == null) {
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok(Result.success(
                nav.navFor(permissions.resolve(auth.getName()))));
    }
}
