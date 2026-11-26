package com.liusongboyy.iam.app;

import com.liusongboyy.iam.common.PagedResult;
import com.liusongboyy.iam.common.Result;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * 应用注册。
 *
 * <p>类级默认拒绝（{@code @PreAuthorize("false")}），每个方法单独授权——
 * 与 {@code AdminUserController} 同一约定：新增一个 handler 时忘了写注解，
 * 结果是"进不去"而不是"谁都能进"。
 */
@RestController
@RequestMapping("/iam/admin/apps")
@PreAuthorize("false")
public class AdminAppController {

    private final AdminAppService service;

    public AdminAppController(AdminAppService service) {
        this.service = service;
    }

    /**
     * 列表。
     *
     * <p>返回两部分合并后的结果：{@code iam_app} 里的记录，加上
     * {@code seedClients} 建的内置客户端（标 {@code builtin=true}）。
     *
     * <p>内置的也返回是刻意的：不显示的话管理员会以为「只有 2 个应用」，
     * 而实际有 5 个客户端在换令牌。
     *
     * <p>分页是**合并空间**的：托管应用走 SQL 分页，内置客户端（最多四个）
     * 读出来在内存里按同一套条件过滤，排在这之后。所以翻到最后一页看到的
     * 是内置客户端，而不是"少了几条"。
     *
     * <p>{@code enabled} 传 null 表示不筛——"全部状态"必须能表达，
     * 否则默认只看启用会让停用的应用看起来像被删了。
     */
    @GetMapping
    @PreAuthorize("@perm.has('iam.apps')")
    public Result<PagedResult<AppView>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String appType,
            @RequestParam(required = false) Boolean enabled) {
        return Result.success(service.list(page, size, keyword, appType, enabled));
    }

    /**
     * 全量清单（点选/提示用，不分页）。
     *
     * <p>路径写在 {@code /{id}} 之前：Spring 优先匹配字面量，这里放前面
     * 是为了让顺序一眼看得出来，不依赖匹配器细节。
     */
    @GetMapping("/options")
    @PreAuthorize("@perm.has('iam.apps')")
    public Result<List<AppView>> options() {
        return Result.success(service.options());
    }

    /** 顶部统计。只算托管应用；内置客户端没有"停用"这个动作，不计入。 */
    @GetMapping("/stats")
    @PreAuthorize("@perm.has('iam.apps')")
    public Result<AdminAppService.AppStats> stats() {
        return Result.success(service.stats());
    }

    @GetMapping("/{id}")
    @PreAuthorize("@perm.has('iam.apps')")
    public Result<AppView> get(@PathVariable long id) {
        return Result.success(service.get(id));
    }

    /**
     * 新建。
     *
     * <p>响应里的 {@code clientSecret} 是**明文且只有这一次**。
     * 前端要立刻展示并提示"关掉就看不到了"。
     */
    @PostMapping
    @PreAuthorize("@perm.has('iam.apps.write')")
    public Result<AdminAppService.Created> create(@RequestBody AppInputs.AppCreate input) {
        return Result.success(service.create(input));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@perm.has('iam.apps.write')")
    public Result<Void> update(@PathVariable long id, @RequestBody AppInputs.AppUpdate input) {
        service.update(id, input);
        return Result.success();
    }

    @PostMapping("/{id}/enabled")
    @PreAuthorize("@perm.has('iam.apps.write')")
    public Result<Void> setEnabled(@PathVariable long id,
                                   @RequestBody AppInputs.AppEnabled input) {
        service.setEnabled(id, input.enabled());
        return Result.success();
    }

    /**
     * 重置密钥。
     *
     * <p>同样只返回一次明文。旧的立刻失效——用它换令牌会得到 401。
     */
    @PostMapping("/{id}/secret")
    @PreAuthorize("@perm.has('iam.apps.write')")
    public Result<String> resetSecret(@PathVariable long id) {
        return Result.success(service.resetSecret(id));
    }

    /**
     * 删除。
     *
     * <p>要求输入 {@code app_code} 确认，且只在从未签发过授权时允许。
     * 这两个条件都在 service 里判——前端的禁用只是别让人白点一次。
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("@perm.has('iam.apps.delete')")
    public Result<Void> delete(@PathVariable long id, @RequestBody AppInputs.AppDelete input) {
        service.delete(id, input == null ? null : input.confirmCode());
        return Result.success();
    }
}
