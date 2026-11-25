package com.liusongboyy.iam.nav;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.liusongboyy.iam.admin.IamAdminException;
import com.liusongboyy.iam.app.AppMapper;
import com.liusongboyy.iam.app.AppRow;
import com.liusongboyy.iam.config.IamProperties;
import com.liusongboyy.iam.permission.PermissionCatalog;
import com.liusongboyy.iam.permission.PermissionTreeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 管理台导航：合并各应用的管理页入口，按当前用户权限过滤。
 *
 * <h2>合并的是「入口」，不是「实现」</h2>
 *
 * <p>点「模型」跳转到问数自己的 {@code /app/admin/models}，看到的仍是
 * 问数管理台的顶栏。这是有意的取舍：各应用技术栈可能不同，统一外壳意味着
 * 一次发布要动所有应用，而 IAM 不该知道「模型页怎么画」。
 *
 * <p>用户拿到的价值是<strong>「一个入口知道所有能进的地方」</strong>，
 * 不是「无处不在的统一外壳」。
 *
 * <h2>过滤在服务端做</h2>
 *
 * <p>前端拿到的就是"能进的"。让前端过滤意味着把用户没有的权限码发给它——
 * 那不是漏洞（前端本来就知道自己的权限），但少一层信息暴露，
 * 且能保证「导航里有的」与「点进去能进的」用的是同一份判据。
 */
@Service
public class AdminNavService {

    private static final Logger log = LoggerFactory.getLogger(AdminNavService.class);

    private final AppMapper apps;
    private final PermissionTreeService tree;
    private final IamProperties properties;
    private final ObjectMapper mapper = new ObjectMapper();

    public AdminNavService(AppMapper apps, PermissionTreeService tree, IamProperties properties) {
        this.apps = apps;
        this.tree = tree;
        this.properties = properties;
    }

    /**
     * IAM 自己的管理页导航。
     *
     * <h2>为什么不走上报</h2>
     *
     * <p>它的上报方就是自己，多绕一圈要处理"自己还没起来"的问题——
     * {@code ApplicationRunner} 在端口监听之前跑，那时调自己的 HTTP 接口
     * 会连接被拒。为一份静态清单引入启动期自依赖，不值得。
     *
     * <p><b>与前端 {@code router.ts} 的 {@code ADMIN_PAGES} 保持一致</b>，
     * 由 {@code AdminNavConsistencyTest} 兜住。
     *
     * <h2>路径是相对的，因为 vue-router 会加 base</h2>
     *
     * <p>前端渲染 IAM 自己的项用 {@code <RouterLink :to>}，它会自动加上
     * router base {@code /iam/app/}。这里写完整路径的话会拼成
     * {@code /iam/app/iam/app/admin/users}——实测踩到过，五个导航项全部 404。
     *
     * <p><b>而外部链接（别的应用）必须是完整路径</b>，因为渲染成
     * {@code <a href>}，没有 base 可加。两者语义不同，见
     * {@code isExternal} 的判据：以 {@code /iam/app/} 开头的是"自己人"。
     *
     * <p>判据反过来也成立：这里写 {@code /admin/users}（不以 {@code /iam/app/}
     * 开头），前端就会把它当成外部链接渲染成 {@code <a href="/admin/users">}，
     * 那个地址在网关上是 404。所以 {@code AdminNavServiceTest} 要断言
     * IAM 自己的项确实以 {@code /admin/} 开头。
     */
    private static final List<NavItem> IAM_ITEMS = List.of(
            new NavItem("用户", "/admin/users", PermissionCatalog.IAM_USERS, null),
            new NavItem("组织", "/admin/orgs", PermissionCatalog.IAM_ORGS, null),
            new NavItem("角色", "/admin/roles", PermissionCatalog.IAM_ROLES, null),
            new NavItem("应用", "/admin/apps", PermissionCatalog.IAM_APPS, null),
            new NavItem("权限审核", "/admin/permissions",
                    PermissionCatalog.IAM_PERMISSIONS_REVIEW, null)
    );

    /**
     * 当前用户可见的合并导航。
     *
     * @param granted 该用户持有的功能权限
     * @return 按应用分组、已过滤的导航。**空分组会被剔除**——
     *         一个只有标题没有项的分组比不显示更让人困惑
     */
    public List<NavSection> navFor(Set<String> granted) {
        List<NavSection> out = new ArrayList<>();

        // ① IAM 自己的（内置，不走库）
        List<NavItem> ownItems = IAM_ITEMS.stream().filter(i -> i.visibleTo(granted)).toList();
        if (!ownItems.isEmpty()) {
            out.add(new NavSection("iam", "平台", ownItems));
        }

        // ② 各应用上报的
        for (AppRow app : apps.selectAll(properties.getTenant())) {
            if (!app.enabled()) {
                continue;
            }
            // iam 自己的导航已经在上面了。它的 nav_json 即使有内容也忽略——
            // 两份来源会让"改哪一份生效"变成一个没有答案的问题
            if ("iam".equals(app.appCode())) {
                continue;
            }
            List<NavSection> sections = parseNav(app);
            for (NavSection s : sections) {
                List<NavItem> visible = s.items().stream()
                        .filter(i -> i.visibleTo(granted))
                        .toList();
                if (!visible.isEmpty()) {
                    out.add(new NavSection(app.appCode(), s.label(), visible));
                }
            }
        }
        return out;
    }

    /**
     * 解析应用上报的导航。
     *
     * <p>解析失败时**返回空并记日志**，不抛：一个应用上报了坏 JSON
     * 不应该让整个导航接口 500——那样所有人都看不到导航，包括
     * 与这个应用无关的人。
     */
    private List<NavSection> parseNav(AppRow app) {
        if (app.navJson() == null || app.navJson().isBlank()) {
            return List.of();
        }
        try {
            NavReport report = mapper.readValue(app.navJson(), NavReport.class);
            List<NavSection> out = new ArrayList<>(report.sections().size());
            for (NavReport.Section s : report.sections()) {
                out.add(new NavSection(app.appCode(), s.label(), s.items()));
            }
            return out;
        } catch (RuntimeException e) {
            // Jackson 3 的 readValue 抛的是运行时异常
            log.warn("应用 {} 的导航 JSON 解析失败，本次跳过：{}", app.appCode(), e.getMessage());
            return List.of();
        }
    }

    /**
     * 保存应用上报的导航。
     *
     * <h2>校验</h2>
     *
     * <ol>
     *   <li>{@code path} 必须以 {@code /} 开头——相对路径在 IAM 的域名下会 404</li>
     *   <li>每个权限码必须存在于 {@code iam_permission}</li>
     *   <li>{@code label} 不能为空</li>
     *   <li>{@code permission} 与 {@code anyPermission} 二选一，不能都空</li>
     * </ol>
     *
     * <p><b>第 2 条最重要</b>：导航项指向一个不存在的权限码时它永远不显示，
     * 而管理员会以为"这个应用没有那个页面"。报错比静默好得多。
     *
     * @throws IamAdminException 校验不过
     */
    public void saveNav(String appCode, NavReport report) {
        saveNav(appCode, report, Set.of());
    }

    /**
     * 带「本次上报里的码」的版本。**只有权限上报会用它**。
     *
     * <h2>不带它为什么是死锁</h2>
     *
     * <p>{@link #saveNav(String, NavReport)} 的校验基准是 {@code tree.allCodes()}，
     * 也就是**库里已审核生效**的码。而新接入的应用第一次上报时，
     * 它的码全部躺在 {@code iam_permission_pending} 里等审核——
     * 主表里一条都没有。
     *
     * <p>于是「导航项引用的码必须已存在」这条校验会把整批上报拒掉，
     * 而那个校验的本意恰恰是"导航项引用的码必须在**本次上报**里"。
     * 结果：新应用永远接不进来，除非有人手工往主表灌种子。
     * 实测踩到：数据质量平台首次接入，上报被自己的导航校验拒了。
     *
     * <p>所以把"本次上报的码"作为白名单传进来。它**不放松**任何别的校验，
     * 也不写库——待审核的码仍然要管理员确认后才进主表，
     * 导航在审核前不会显示给任何人（{@code navFor} 按 granted 过滤，
     * 而 granted 来自主表）。
     *
     * @param reportedNow 本次上报的码。可为空（那就是旧行为）
     */
    public void saveNav(String appCode, NavReport report, Set<String> reportedNow) {
        if (report == null) {
            return;
        }
        Set<String> known = new LinkedHashSet<>(tree.allCodes());
        if (reportedNow != null) {
            known.addAll(reportedNow);
        }

        for (NavReport.Section s : report.sections()) {
            if (s.label() == null || s.label().isBlank()) {
                throw new IamAdminException("导航分组缺少 label");
            }
            for (NavItem item : s.items()) {
                if (item.label() == null || item.label().isBlank()) {
                    throw new IamAdminException("「" + s.label() + "」下有导航项缺少 label");
                }
                if (item.path() == null || !item.path().startsWith("/")) {
                    throw new IamAdminException(
                            "导航项「" + item.label() + "」的 path 必须以 / 开头，实际：" + item.path());
                }
                List<String> codes = item.allCodes();
                if (codes.isEmpty()) {
                    throw new IamAdminException(
                            "导航项「" + item.label() + "」必须给 permission 或 anyPermission");
                }
                for (String code : codes) {
                    if (!known.contains(code)) {
                        throw new IamAdminException(
                                "导航项「" + item.label() + "」引用了不存在的权限码「" + code
                                        + "」。它必须在本应用的权限上报里，否则这一项永远不会显示");
                    }
                }
            }
        }

        try {
            // 存原始上报（不含 appCode），读的时候再补——这样应用改了自己的
            // 编码也不影响存储内容
            String json = mapper.writeValueAsString(report);
            apps.updateNavJson(properties.getTenant(), appCode, json);
            log.info("应用 {} 的导航已更新：{} 个分组", appCode, report.sections().size());
        } catch (JacksonException e) {
            throw new IamAdminException("导航序列化失败：" + e.getMessage());
        }
    }

    /**
     * 供一致性测试用：IAM 内置导航的全部路径与权限码。
     */
    public static List<NavItem> iamItems() {
        return IAM_ITEMS;
    }

    /**
     * 校验用：导航项引用的码是否都在权限目录里。
     *
     * <p>抽出来是为了让测试能单独验证这段逻辑，而不必构造整个服务。
     */
    List<String> unknownCodes(NavReport report, Set<String> known) {
        Map<String, String> out = new LinkedHashMap<>();
        for (NavReport.Section s : report.sections()) {
            for (NavItem item : s.items()) {
                for (String code : item.allCodes()) {
                    if (!known.contains(code)) {
                        out.putIfAbsent(code, item.label());
                    }
                }
            }
        }
        Set<String> uniq = new LinkedHashSet<>(out.keySet());
        return new ArrayList<>(uniq);
    }
}
