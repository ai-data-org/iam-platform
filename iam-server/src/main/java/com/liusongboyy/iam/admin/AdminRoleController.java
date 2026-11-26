package com.liusongboyy.iam.admin;

import com.liusongboyy.iam.common.PagedResult;
import com.liusongboyy.iam.common.Result;
import com.liusongboyy.iam.role.RoleRow;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 角色管理。code 不可改，见 {@link AdminRoleService}。
 *
 * <p>类级默认拒绝，见 {@code AdminUserController} 的说明。
 */
@RestController
@RequestMapping("/iam/admin/roles")
@PreAuthorize("false")
public class AdminRoleController {

    private final AdminRoleService service;

    public AdminRoleController(AdminRoleService service) {
        this.service = service;
    }

    /**
     * 分页列表。
     *
     * <p>与用户页同一套查询参数：{@code page / size / keyword / category}。
     * 前端两个页面的搜索框、分页器与统计条因此长得一样。
     *
     * <p>{@code category} 只接受 ADMIN / DATA / FUNCTION，其他值报 400 而不是静默
     * 忽略——静默忽略会让界面显示"全部"却少了角色。
     */
    @GetMapping
    @PreAuthorize("@perm.has('iam.roles')")
    public Result<PagedResult<RoleRow>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category) {
        return Result.success(service.list(page, size, keyword, category));
    }

    /**
     * 全量角色清单（点选器用，不分页）。
     *
     * <p>「给用户分配角色」必须能看到全部角色；那里用分页列表会漏角色，
     * 而漏掉的表现是"搜不到这个角色"，看起来像角色不存在。
     *
     * <p>路径写在 {@code /{id}} 之**前**——Spring 会优先匹配字面量，
     * 但顺序放在这里更不容易被后来的 {@code /{id}} 处理器误解。
     */
    @GetMapping("/options")
    @PreAuthorize("@perm.hasAny('iam.roles','iam.users.roles')")
    public Result<List<RoleRow>> options() {
        return Result.success(service.options());
    }

    /** 顶部统计。与列表分开，避免翻页时重复算全量。 */
    @GetMapping("/stats")
    @PreAuthorize("@perm.has('iam.roles')")
    public Result<AdminRoleService.RoleStats> stats() {
        return Result.success(service.stats());
    }

    @PostMapping
    @PreAuthorize("@perm.has('iam.roles.write')")
    public Result<Void> create(@RequestBody AdminInputs.RoleCreate input) {
        service.create(input);
        return Result.success();
    }

    @PutMapping("/{id}")
    @PreAuthorize("@perm.has('iam.roles.write')")
    public Result<Void> update(@PathVariable long id, @RequestBody AdminInputs.RoleUpdate input) {
        service.update(id, input);
        return Result.success();
    }
}
