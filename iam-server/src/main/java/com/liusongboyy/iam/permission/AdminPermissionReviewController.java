package com.liusongboyy.iam.permission;

import com.liusongboyy.iam.common.Result;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 权限审核。
 *
 * <p>类级默认拒绝，每个方法单独授权——与 {@code AdminAppController} 同一约定。
 */
@RestController
@RequestMapping("/iam/admin/permissions")
@PreAuthorize("false")
public class AdminPermissionReviewController {

    private final PermissionReviewService service;

    public AdminPermissionReviewController(PermissionReviewService service) {
        this.service = service;
    }

    /** 待审核列表。 */
    @GetMapping("/pending")
    @PreAuthorize("@perm.has('iam.permissions.review')")
    public Result<List<PendingRow>> pending() {
        return Result.success(service.listPending());
    }

    @GetMapping("/pending/count")
    @PreAuthorize("@perm.has('iam.permissions.review')")
    public Result<Long> pendingCount() {
        return Result.success(service.countPending());
    }

    /**
     * 批量通过。
     *
     * <p>整批在一个事务里：部分成功会让"通过了 8 个、剩下 2 个不知道为什么
     * 没通过"变成管理员要逐个排查的事。
     */
    @PostMapping("/pending/approve")
    @PreAuthorize("@perm.has('iam.permissions.review')")
    public Result<Integer> approve(@RequestBody Ids input, Authentication auth) {
        return Result.success(service.approve(input.ids(), auth.getName()));
    }

    @PostMapping("/pending/reject")
    @PreAuthorize("@perm.has('iam.permissions.review')")
    public Result<Integer> reject(@RequestBody Ids input, Authentication auth) {
        return Result.success(service.reject(input.ids(), auth.getName()));
    }

    /**
     * 下线一个权限项。
     *
     * <p>只标记、不删除——角色上还挂着它，直接删会让权限静默消失。
     */
    @PostMapping("/{code}/retire")
    @PreAuthorize("@perm.has('iam.permissions.review')")
    public Result<Void> retire(@PathVariable String code) {
        service.retire(code);
        return Result.success();
    }

    @PostMapping("/{code}/unretire")
    @PreAuthorize("@perm.has('iam.permissions.review')")
    public Result<Void> unretire(@PathVariable String code) {
        service.unretire(code);
        return Result.success();
    }

    /** 批量操作的入参。 */
    public record Ids(List<Long> ids) {
    }
}
