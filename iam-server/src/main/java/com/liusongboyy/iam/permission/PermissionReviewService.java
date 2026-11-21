package com.liusongboyy.iam.permission;

import com.liusongboyy.iam.admin.IamAdminException;
import com.liusongboyy.iam.config.IamProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 权限码审核：待审核 → 生效 / 拒绝。
 *
 * <h2>为什么要审核</h2>
 *
 * <p>上报是**代码行为**，一个 bug 可能上报一堆垃圾码。而权限码一旦
 * 分配给角色，清理很麻烦——你得先找出哪些角色挂了它。
 *
 * <p>审核是那道闸：新码先进待审核，管理员确认后才出现在配置界面。
 *
 * <h2>批量通过</h2>
 *
 * <p>一次上报可能新增 20 个码，逐个点通过是灾难。所以接口收 id 列表，
 * 一次事务里全通过。
 *
 * <h2>拒绝之后还能再来</h2>
 *
 * <p>已拒绝的码再次上报时会重新变成待审核（见
 * {@link PendingMapper#deleteRejected}）。否则"应用改好了重新上报"
 * 这件事永远表达不出来。
 */
@Service
public class PermissionReviewService {

    private static final Logger log = LoggerFactory.getLogger(PermissionReviewService.class);

    private final PermissionMapper permissions;
    private final PendingMapper pending;
    private final IamProperties properties;

    public PermissionReviewService(PermissionMapper permissions, PendingMapper pending,
                                   IamProperties properties) {
        this.permissions = permissions;
        this.pending = pending;
        this.properties = properties;
    }

    public List<PendingRow> listPending() {
        return pending.selectPending(properties.getTenant());
    }

    public long countPending() {
        return pending.countPending(properties.getTenant());
    }

    /**
     * 批量通过。
     *
     * <p>整批在一个事务里：部分成功会让"通过了 8 个、剩下 2 个不知道为什么没通过"
     * 变成管理员要逐个排查的事。
     *
     * @return 实际通过的条数
     */
    @Transactional(rollbackFor = Exception.class)
    public int approve(List<Long> ids, String operator) {
        String tenant = properties.getTenant();
        List<Long> targets = requireIds(ids);

        int approved = 0;
        for (long id : targets) {
            PendingRow row = pending.selectPendingById(tenant, id);
            if (row == null) {
                // 可能被别人先审了。跳过而不是报错——批量操作里
                // "这一条已经不是待审核了"不该让整批失败
                log.debug("待审核记录不存在或已处理：id={}", id);
                continue;
            }

            // 已经存在（可能是另一个应用上报过同名码）就不重复插
            if (permissions.countByCode(tenant, row.code()) == 0) {
                Map<String, Object> params = new HashMap<>();
                params.put("tenant", tenant);
                params.put("appCode", row.appCode());
                params.put("code", row.code());
                params.put("label", row.label());
                params.put("kind", row.kind());
                params.put("parentCode", row.parentCode());
                params.put("sensitive", row.sensitive());
                params.put("sortNo", nextSortNo(tenant, row.appCode()));
                permissions.insert(params);
            }

            pending.review(tenant, id, "APPROVED", operator);
            approved++;
        }

        log.info("权限审核通过 {} 条 by={}", approved, operator);
        return approved;
    }

    /**
     * 批量拒绝。
     *
     * <p>拒绝不改库里的权限项——那些码本来就没进去过。
     */
    @Transactional(rollbackFor = Exception.class)
    public int reject(List<Long> ids, String operator) {
        String tenant = properties.getTenant();
        List<Long> targets = requireIds(ids);

        int rejected = 0;
        for (long id : targets) {
            rejected += pending.review(tenant, id, "REJECTED", operator);
        }
        log.info("权限审核拒绝 {} 条 by={}", rejected, operator);
        return rejected;
    }

    /**
     * 下线一个权限项。
     *
     * <p><b>只标记、不删除。</b>角色上还挂着它，直接删会让角色的权限
     * 静默消失——那是最难查的一类问题。
     *
     * <p>下线后它不再出现在配置界面，但**已授予的仍然生效**。
     * 要不要从角色上摘掉，由管理员决定。
     */
    @Transactional(rollbackFor = Exception.class)
    public void retire(String code) {
        if (permissions.retire(properties.getTenant(), code) == 0) {
            throw new IamAdminException("权限码不存在或已下线：" + code);
        }
        log.info("权限码已下线：{}", code);
    }

    /** 恢复上线。下错了可以撤回。 */
    @Transactional(rollbackFor = Exception.class)
    public void unretire(String code) {
        permissions.unretire(properties.getTenant(), code);
        log.info("权限码已恢复上线：{}", code);
    }

    private static List<Long> requireIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IamAdminException("请选择要处理的权限码");
        }
        return ids;
    }

    /** 新码排在同应用末尾。用当前最大值 + 1，不重排已有的。 */
    private int nextSortNo(String tenant, String appCode) {
        return permissions.selectActive(tenant).stream()
                .filter(p -> p.appCode().equals(appCode))
                .mapToInt(PermissionRow::sortNo)
                .max()
                .orElse(0) + 1;
    }
}
