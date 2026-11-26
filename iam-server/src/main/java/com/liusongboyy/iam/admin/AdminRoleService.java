package com.liusongboyy.iam.admin;

import com.liusongboyy.iam.common.PageQuery;
import com.liusongboyy.iam.common.PagedResult;
import com.liusongboyy.iam.config.IamProperties;
import com.liusongboyy.iam.role.RoleMapper;
import com.liusongboyy.iam.role.RoleRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 角色管理。
 *
 * <h2>code 不可改</h2>
 *
 * <p>权限配置（数据策略、助手授权）按 code 引用角色，改名等于让这些配置静默失效。
 * 因此更新接口只接受名称、分类、描述与启用状态。
 *
 * <h2>分类沿用 ADR-0004</h2>
 *
 * <p>ADMIN（管理台）/ DATA（数据权限）/ FUNCTION（功能）。混淆三者的后果是提权：
 * 把数据权限角色当管理台角色授予，等于让被权限约束的人去改约束自己的规则。
 */
@Service
public class AdminRoleService {

    private static final Logger log = LoggerFactory.getLogger(AdminRoleService.class);
    private static final Set<String> CATEGORIES = Set.of("ADMIN", "DATA", "FUNCTION");

    private final RoleMapper roles;
    private final IamProperties properties;

    public AdminRoleService(RoleMapper roles, IamProperties properties) {
        this.roles = roles;
        this.properties = properties;
    }

    /**
     * 分页列表。
     *
     * <h2>服务端分页</h2>
     *
     * <p>以前一次返回全部角色。角色规模通常只有几十，但管理台的分页器、
     * 搜索框与统计条要和用户页一致——三个页面长得不一样，管理员就要
     * 每次重新找"这页的搜索框在哪"。
     *
     * <p>改用 {@code selectPage} 之后，角色页有了真正的服务端过滤：
     * 关键词同时搜角色码、名称与说明，分类是等值筛选。
     *
     * <p><b>内置超管的权限项数在 SQL 里是 0</b>（它不落
     * {@code iam_role_permission}），界面按 {@code code} 单独显示"全部"，
     * 与 {@code AdminRolePermissionService.countOf} 的口径一致。
     */
    public PagedResult<RoleRow> list(int page, int size, String keyword, String category) {
        int pageSize = PageQuery.pageSize(size);
        int requestedPage = PageQuery.requestedPage(page);
        String tenant = properties.getTenant();
        String categoryFilter = normalizeCategoryFilter(category);
        String like = PageQuery.likePattern(keyword);

        long total = roles.countPage(tenant, categoryFilter, like);
        if (total == 0) {
            return PagedResult.empty(requestedPage, pageSize);
        }
        int actualPage = PageQuery.actualPage(requestedPage, total, pageSize);
        List<RoleRow> items = roles.selectPage(tenant, categoryFilter, like,
                pageSize, PageQuery.offset(actualPage, pageSize));
        return new PagedResult<>(items, total, actualPage, pageSize);
    }

    /**
     * 全量角色清单，**不分页**。
     *
     * <p>给「分配角色」「新建用户」这类点选器用：那里必须看到全部角色，
     * 漏掉一个就等于"这个角色授不出去"，而且表现是沉默的——
     * 管理员搜不到它，只会以为角色不存在。
     *
     * <p>角色规模是十级（见 {@code RoleMapper}），一次取全量是安全的；
     * 与列表页的分页是两回事，别把它当成"绕过分页的后门"。
     */
    public List<RoleRow> options() {
        return roles.selectAll(properties.getTenant());
    }

    /** 顶部统计。全量口径，不随筛选变化。 */
    public RoleStats stats() {
        RoleMapper.RoleStatsRow row = roles.selectStats(properties.getTenant());
        return new RoleStats(row.total(), row.enabled(), row.disabled(), row.configured());
    }

    /**
     * 分类筛选：空 = 不筛；非法值报错而不是静默忽略。
     *
     * <p>静默忽略会让界面显示"全部分类"却少了角色，看起来像数据丢了。
     */
    private static String normalizeCategoryFilter(String category) {
        if (category == null || category.isBlank()) {
            return null;
        }
        String c = category.trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(c)) {
            throw new IamAdminException("角色分类只能是 ADMIN / DATA / FUNCTION");
        }
        return c;
    }

    @Transactional(rollbackFor = Exception.class)
    public void create(AdminInputs.RoleCreate input) {
        String code = require(input.code(), "角色码不能为空");
        String name = require(input.name(), "角色名称不能为空");
        String category = normalizeCategory(input.category());
        try {
            roles.insertRole(properties.getTenant(), code, name, category,
                    blankToNull(input.description()),
                    input.enabled() == null || input.enabled());
        } catch (DuplicateKeyException e) {
            throw new IamAdminException("角色码已存在：" + code);
        }
        log.info("新增角色：code={} category={}", code, category);
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(long id, AdminInputs.RoleUpdate input) {
        RoleRow current = roles.selectById(properties.getTenant(), id);
        if (current == null) {
            throw new IamAdminException("角色不存在：id=" + id);
        }

        boolean nextEnabled = input.enabled() == null ? current.enabled() : input.enabled();
        // 内置超管角色一旦停用，所有超管用户立即失去全部权限——而他们
        // 正是唯一还能改回来的人。这个锁死只能靠改库解开
        if (com.liusongboyy.iam.permission.PermissionCatalog.BUILTIN_SUPER_ROLE
                .equals(current.code()) && current.enabled() && !nextEnabled) {
            throw new IamAdminException(
                    "「" + current.code() + "」是内置超级管理员角色，不能停用");
        }

        roles.updateRole(id,
                input.name() == null || input.name().isBlank() ? current.name() : input.name().trim(),
                input.category() == null || input.category().isBlank()
                        ? current.category() : normalizeCategory(input.category()),
                input.description() == null ? current.description() : blankToNull(input.description()),
                nextEnabled);
        log.info("更新角色：id={}", id);
    }

    private static String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return "DATA";
        }
        String c = category.trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(c)) {
            throw new IamAdminException("角色分类只能是 ADMIN / DATA / FUNCTION");
        }
        return c;
    }

    private static String require(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IamAdminException(message);
        }
        return value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 顶部四个数字。 */
    public record RoleStats(long total, long enabled, long disabled, long configured) {
    }
}
