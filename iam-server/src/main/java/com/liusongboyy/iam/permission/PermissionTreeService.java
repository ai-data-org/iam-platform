package com.liusongboyy.iam.permission;

import com.liusongboyy.iam.config.IamProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 权限树：**从库读**，不再是代码常量。
 *
 * <h2>阶段 3 之前是 PermissionCatalog.TREE</h2>
 *
 * <p>那时 IAM 的代码里躺着 27 条 {@code ASK_ADMIN_*} 常量，问数加一个
 * 管理页要在 IAM 改代码、重新发布 IAM。仓库拆开了，这个反向耦合反而更刺眼。
 *
 * <p>现在权限项由应用上报（{@link PermissionReportingService}），
 * 审核通过后进 {@code iam_permission}，本类负责把它组装成树。
 *
 * <h2>为什么带缓存</h2>
 *
 * <p>{@link EffectivePermissionResolver} 在**每次请求**的鉴权路径上
 * （{@code @perm.has}），每次查库拼树太重。缓存与它同一套 TTL（默认 5 秒），
 * 语义一致："改完权限多久生效"的上限。
 *
 * <p>缓存是**整体快照**而不是按用户：树的结构对所有用户一样，
 * 按用户缓存只会让内存按人数增长。
 */
@Component
public class PermissionTreeService {

    private static final Logger log = LoggerFactory.getLogger(PermissionTreeService.class);

    private final PermissionMapper permissions;
    private final IamProperties properties;
    private final long ttlMillis;

    /**
     * 当前快照。
     *
     * <p>用 {@code AtomicReference} 存整个对象：读路径无锁，
     * 过期时由第一个读到的线程重建（可能有并发重复构建，但代价是一次
     * 数据库查询，而正确性不受影响）。
     */
    private final AtomicReference<Snapshot> snapshot = new AtomicReference<>();

    public PermissionTreeService(PermissionMapper permissions, IamProperties properties) {
        this.permissions = permissions;
        this.properties = properties;
        this.ttlMillis = Math.max(0, properties.getFunctionalPermissions().getCacheSeconds() * 1000L);
    }

    /** 权限树。界面据此渲染分组与勾选项。 */
    public List<PermissionCatalog.Node> tree() {
        return snapshot().tree();
    }

    /** 全部可勾选的码（不含 MODULE 与已下线的）。 */
    public Set<String> allCodes() {
        return snapshot().codes();
    }

    /** 某应用下的全部码。管理台按应用分区展示时用。 */
    public Set<String> codesOfApp(String appCode) {
        Set<String> out = new LinkedHashSet<>();
        for (PermissionRow row : snapshot().rows()) {
            if (row.appCode().equals(appCode)) {
                out.add(row.code());
            }
        }
        return Set.copyOf(out);
    }

    public boolean contains(String code) {
        return allCodes().contains(code);
    }

    /**
     * 补全父级：勾了子项页面就必须能看到。
     *
     * <p>不补的话会出现"能点新增但看不到那个页面"的自相矛盾状态。
     */
    public Set<String> withParents(Set<String> codes) {
        Map<String, String> parentOf = snapshot().parentOf();
        Set<String> out = new LinkedHashSet<>(codes == null ? Set.of() : codes);

        // **必须递归补齐。** 只补一层的话，三级树（模块 → 页面 → 动作）
        // 里勾最底下的动作，页面补上了但模块没补——结果是"能点新增，
        // 但导航里看不到那个模块"。实测踩到过。
        //
        // 用工作队列而不是递归：链深由数据决定，而数据来自应用上报，
        // 恶意或错误的上报可能造出很长的链
        java.util.Deque<String> queue = new java.util.ArrayDeque<>(out);
        while (!queue.isEmpty()) {
            String parent = parentOf.get(queue.poll());
            if (parent != null && out.add(parent)) {
                queue.add(parent);
            }
        }
        return Set.copyOf(out);
    }

    /** 角色权限改动 / 审核通过后主动失效，避免"改完要等 5 秒"。 */
    public void invalidate() {
        snapshot.set(null);
    }

    // ── 内部 ──

    private Snapshot snapshot() {
        Snapshot s = snapshot.get();
        if (s != null && s.expiresAt() > System.currentTimeMillis()) {
            return s;
        }
        Snapshot fresh = build();
        snapshot.set(fresh);
        return fresh;
    }

    private Snapshot build() {
        List<PermissionRow> rows = permissions.selectActive(properties.getTenant());

        // 按 code 建索引，供 parent 查找
        Map<String, PermissionRow> byCode = new LinkedHashMap<>();
        for (PermissionRow row : rows) {
            byCode.put(row.code(), row);
        }

        // 建树：先按 parent_code 分组，再从根（parent 为空）开始组装。
        // **不能假设上报顺序**——应用可能先报子后报父
        Map<String, List<PermissionRow>> childrenOf = new LinkedHashMap<>();
        List<PermissionRow> roots = new ArrayList<>();
        for (PermissionRow row : rows) {
            String parent = row.parentCode();
            if (parent == null || parent.isBlank() || !byCode.containsKey(parent)) {
                // parent 指向一个不存在的码：当成根，而不是丢弃。
                // 丢弃会让它从配置界面消失，而管理员会以为"权限没了"
                if (parent != null && !parent.isBlank()) {
                    log.warn("权限 {} 的 parent「{}」不存在，按根节点处理", row.code(), parent);
                }
                roots.add(row);
            } else {
                childrenOf.computeIfAbsent(parent, k -> new ArrayList<>()).add(row);
            }
        }

        /*
         * **按应用分组**，每个应用一个顶层节点。
         *
         * 之前是"库里有哪些顶层模块就并列显示哪些"——于是 ask 的两个模块
         * （问数管理台、问数页）与 iam 的模块三个并列。管理员看到的是
         * 「IAM 账号中心 / 问数管理台 / 问数页」，看不出后两个是同一个应用。
         *
         * 现在按 app_code 归组：
         *
         *   IAM  → 用户 / 组织 / 角色 / 应用 / 权限审核
         *   问数 → 问数管理台（数据源/模型/…）、问数页（图表/反馈）
         *
         * 应用级的顶层节点**不可勾选**：它只是分组，勾一个"应用"没有语义。
         */
        Map<String, List<PermissionRow>> rootsByApp = new LinkedHashMap<>();
        for (PermissionRow root : roots) {
            rootsByApp.computeIfAbsent(root.appCode(), k -> new ArrayList<>()).add(root);
        }

        List<PermissionCatalog.Node> tree = new ArrayList<>(rootsByApp.size());
        for (Map.Entry<String, List<PermissionRow>> e : rootsByApp.entrySet()) {
            List<PermissionCatalog.Node> children = new ArrayList<>();
            for (PermissionRow root : e.getValue()) {
                children.add(toNode(root, childrenOf));
            }
            tree.add(new PermissionCatalog.Node(
                    // 应用级节点的 code 是 appCode 本身，但**不可勾选**——
                    // 它不在 codes 集合里（见下面 collect），所以前端勾不上
                    e.getKey(), appLabel(e.getKey()), PermissionCatalog.Kind.MODULE,
                    false, children));
        }

        Set<String> codes = new LinkedHashSet<>();
        Map<String, String> parentOf = new LinkedHashMap<>();
        for (PermissionRow row : rows) {
            // MODULE 不可勾选，不进 codes
            if (row.kindEnum() != PermissionKind.MODULE) {
                codes.add(row.code());
            }
            if (row.parentCode() != null && !row.parentCode().isBlank()) {
                parentOf.put(row.code(), row.parentCode());
            }
        }

        log.debug("权限树已重建：{} 个节点，{} 个可勾选", rows.size(), codes.size());
        return new Snapshot(tree, Set.copyOf(codes), List.copyOf(rows),
                Map.copyOf(parentOf), System.currentTimeMillis() + ttlMillis);
    }

    /**
     * 应用在权限树里的分组名。
     *
     * <p><b>平台本体固定叫「账号中心」，其余一律用 appCode。</b>
     *
     * <p>以前这里还写死了 {@code case "ask" -> "问数"}。那是拆分期的遗留：
     * 平台代码里出现任何一个具体应用的名字，就意味着接第三个应用要改代码。
     *
     * <p>为什么不用 {@code iam_app.name}：它是管理员可改的展示名
     * （"问数"可能被改成"智能问数"），而权限树里需要的是**稳定的应用身份**
     * ——改个名字不该让权限树的标题跟着变，否则同一次配置在不同时间看到的
     * 分组不是同一个东西。管理台要给应用起好名字，那是应用列表页的事。
     */
    private static String appLabel(String appCode) {
        return "iam".equals(appCode) ? "账号中心" : appCode;
    }

    private static PermissionCatalog.Node toNode(PermissionRow row,
                                                 Map<String, List<PermissionRow>> childrenOf) {
        List<PermissionCatalog.Node> children = new ArrayList<>();
        for (PermissionRow child : childrenOf.getOrDefault(row.code(), List.of())) {
            children.add(toNode(child, childrenOf));
        }
        PermissionCatalog.Kind kind = switch (row.kindEnum()) {
            case MODULE -> PermissionCatalog.Kind.MODULE;
            case PAGE -> PermissionCatalog.Kind.PAGE;
            case ACTION, DATA -> PermissionCatalog.Kind.ACTION;
        };
        return new PermissionCatalog.Node(row.code(), row.label(), kind,
                row.sensitive(), children);
    }

    private record Snapshot(List<PermissionCatalog.Node> tree,
                            Set<String> codes,
                            List<PermissionRow> rows,
                            Map<String, String> parentOf,
                            long expiresAt) {
    }
}
