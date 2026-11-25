package com.liusongboyy.iam.permission;

import com.liusongboyy.iam.admin.IamAdminException;
import com.liusongboyy.iam.app.AppInputs;
import com.liusongboyy.iam.app.AppMapper;
import com.liusongboyy.iam.app.AppRow;
import com.liusongboyy.iam.config.IamProperties;
import com.liusongboyy.iam.nav.AdminNavService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 权限上报：应用把自己的权限清单推给 IAM。
 *
 * <h2>为什么由应用上报，而不是 IAM 手工配</h2>
 *
 * <p>权限清单是**代码的一部分**——{@code @PreAuthorize("@perm.has('ask.admin.models')")}
 * 写在应用的控制器上，那个字符串就是事实来源。由 IAM 维护必然漂移：
 * IAM 里写 {@code ask.admin.model}（少个 s），权限永远不生效，
 * 而症状是"按钮点了 403"，没人会想到去 IAM 查拼写。
 *
 * <h2>三种变更的处理</h2>
 *
 * <table>
 *   <tr><th>情况</th><th>处理</th><th>为什么</th></tr>
 *   <tr><td>新权限码</td><td>进待审核</td>
 *       <td>上报是代码行为，一个 bug 可能上报一堆垃圾码。
 *           而权限码一旦分给角色，清理很麻烦</td></tr>
 *   <tr><td>标签变更</td><td>直接更新</td><td>只是文案，不影响授权关系</td></tr>
 *   <tr><td>权限码消失</td><td><b>什么都不做</b></td>
 *       <td>见下</td></tr>
 * </table>
 *
 * <h2>「消失」为什么不处理</h2>
 *
 * <p>应用上报的清单少了某个码，可能是：
 *
 * <ul>
 *   <li>真的删了那个功能（该下线）</li>
 *   <li>上报代码有 bug 少传了（<b>不该下线</b>）</li>
 *   <li>应用降级回旧版本（<b>不该下线</b>）</li>
 * </ul>
 *
 * <p><b>区分不了。</b>所以三件事都不做——下线也要管理员在管理台手动确认。
 * 这让"应用上报了个空清单"变成"管理台多了一堆待审核"，
 * 而不是"所有人的权限突然全没了"。
 */
@Service
public class PermissionReportingService {

    private static final Logger log = LoggerFactory.getLogger(PermissionReportingService.class);

    private final PermissionMapper permissions;
    private final PendingMapper pending;
    private final AppMapper apps;
    private final AdminNavService nav;
    private final IamProperties properties;

    public PermissionReportingService(PermissionMapper permissions, PendingMapper pending,
                                      AppMapper apps, AdminNavService nav,
                                      IamProperties properties) {
        this.permissions = permissions;
        this.pending = pending;
        this.apps = apps;
        this.nav = nav;
        this.properties = properties;
    }

    /**
     * 接收一次上报。
     *
     * @return 本次上报的统计（新增待审核 / 更新标签 / 未变化）
     */
    @Transactional(rollbackFor = Exception.class)
    public ReportResult report(String appCode, AppInputs.PermissionReport input) {
        String tenant = properties.getTenant();
        AppRow app = apps.selectAll(tenant).stream()
                .filter(a -> a.appCode().equals(appCode))
                .findFirst()
                .orElseThrow(() -> new IamAdminException("应用不存在：" + appCode));

        if (input == null || input.permissions() == null || input.permissions().isEmpty()) {
            // **空清单不删任何东西**（见类注释）。但也别静默成功——
            // 应用可能是配错了 appCode 或者构建漏了常量
            log.warn("应用 {} 上报了空权限清单，未做任何变更", appCode);
            return new ReportResult(0, 0, 0);
        }

        // ① 先全量校验，任何一条不合法就整体拒绝。
        //    部分成功会让库处于"一半新一半旧"的状态，而那种状态没有对应的
        //    语义——管理员看到的是一个既不是这次也不是上次的清单
        Set<String> seen = new LinkedHashSet<>();
        for (AppInputs.PermissionItem item : input.permissions()) {
            validate(appCode, item);
            if (!seen.add(item.code())) {
                throw new IamAdminException("上报里出现重复的权限码：" + item.code());
            }
        }

        // ② parent 必须在本次上报里，或库里已有（允许分批上报）
        Set<String> known = new LinkedHashSet<>(seen);
        known.addAll(permissions.selectActiveCodesByApp(tenant, appCode));
        for (AppInputs.PermissionItem item : input.permissions()) {
            if (item.parent() != null && !item.parent().isBlank()
                    && !known.contains(item.parent())) {
                throw new IamAdminException(
                        "权限 " + item.code() + " 的 parent「" + item.parent()
                                + "」不在本次上报里，库里也没有");
            }
        }

        int added = 0;
        int updated = 0;
        int unchanged = 0;

        for (AppInputs.PermissionItem item : input.permissions()) {
            PermissionRow existing = permissions.selectByCode(tenant, item.code());

            if (existing == null) {
                // 新码 → 待审核。**不直接进主表**：那等于让应用的单次上报
                // 直接改变"哪些权限可以授予角色"
                pending.deleteRejected(tenant, item.code());
                pending.insertPending(tenant, appCode, item.code(), item.label(),
                        item.kind(), blankToNull(item.parent()), item.sensitiveOrFalse());
                added++;
                continue;
            }

            // 已存在：只同步展示字段。**不动 retired_at**——
            // 重新上报不该把"管理员手动下线的码"自动复活
            boolean metaChanged = !existing.label().equals(item.label())
                    || !existing.kind().equals(item.kind())
                    || !java.util.Objects.equals(existing.parentCode(), blankToNull(item.parent()))
                    || existing.sensitive() != item.sensitiveOrFalse();
            if (metaChanged) {
                permissions.updateMeta(tenant, item.code(), item.label(), item.kind(),
                        blankToNull(item.parent()), item.sensitiveOrFalse());
                updated++;
            } else {
                unchanged++;
            }
        }

        // 导航：校验后存。**放在权限校验之后**——导航项引用的码必须在
        // 本次上报或库里已有，否则那一项永远不会显示。
        //
        // **必须把 seen 传进去**：新接入的应用首次上报时，它的码全部在
        // iam_permission_pending 里等审核，主表一条都没有。只按主表校验
        // 会把整批上报拒掉，于是那个应用永远接不进来（实测踩到）。
        if (input.nav() != null) {
            nav.saveNav(appCode, input.nav(), seen);
        }

        apps.touchLastReport(tenant, app.id());

        // 「消失」的码：只记日志，不动数据
        Set<String> missing = new LinkedHashSet<>(permissions.selectActiveCodesByApp(tenant, appCode));
        missing.removeAll(seen);
        if (!missing.isEmpty()) {
            log.info("应用 {} 本次未上报 {} 个已有权限码（可能是删了功能、上报有 bug、或降级）：{}",
                    appCode, missing.size(), missing);
        }

        log.info("权限上报：app={} v={} 新增待审核={} 更新={} 未变={}",
                appCode, input.appVersion(), added, updated, unchanged);
        return new ReportResult(added, updated, unchanged);
    }

    /**
     * 单条校验。
     *
     * <p><b>前缀校验最重要。</b>不校验的话库里会混进 {@code iam.users}
     * 被 {@code ask} 应用上报这种脏数据，而脏了之后"按应用查权限"
     * 全要改成模糊匹配。
     */
    private void validate(String appCode, AppInputs.PermissionItem item) {
        if (item == null) {
            throw new IamAdminException("上报里有空的权限项");
        }
        String code = item.code();
        if (code == null || code.isBlank()) {
            throw new IamAdminException("权限码不能为空");
        }
        if (!code.startsWith(appCode + ".")) {
            throw new IamAdminException(
                    "权限码「" + code + "」必须以「" + appCode + ".」开头");
        }
        if (item.label() == null || item.label().isBlank()) {
            throw new IamAdminException("权限「" + code + "」缺少 label");
        }
        try {
            PermissionKind.parse(item.kind());
        } catch (IllegalArgumentException e) {
            throw new IamAdminException("权限「" + code + "」：" + e.getMessage());
        }
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    /** 上报结果。 */
    public record ReportResult(int pendingAdded, int updated, int unchanged) {
    }
}
