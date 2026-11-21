package com.liusongboyy.iam.permission;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** {@code iam_permission_pending} 的读写。 */
@Mapper
public interface PendingMapper {

    /**
     * 待审核列表。
     *
     * <p>只查 {@code PENDING}：已通过/已拒绝的记录留着是为了追溯，
     * 但不该出现在待办里。
     */
    @Select("""
            SELECT id, app_code AS appCode, code, label, kind,
                   parent_code AS parentCode, `sensitive`, status,
                   reported_at AS reportedAt
            FROM iam_permission_pending
            WHERE tenant_id = #{tenant} AND status = 'PENDING'
            ORDER BY app_code, reported_at, code
            """)
    List<PendingRow> selectPending(@Param("tenant") String tenant);

    @Select("""
            SELECT id, app_code AS appCode, code, label, kind,
                   parent_code AS parentCode, `sensitive`, status,
                   reported_at AS reportedAt
            FROM iam_permission_pending
            WHERE tenant_id = #{tenant} AND status = 'PENDING' AND id = #{id}
            """)
    PendingRow selectPendingById(@Param("tenant") String tenant, @Param("id") long id);

    /**
     * 记一条待审核。
     *
     * <p>用 {@code INSERT IGNORE}：同一个码可能被重复上报（应用重启了），
     * 而唯一键是 {@code (tenant, code, status)}——第二次上报会撞上
     * 已存在的 PENDING 行，忽略即可。
     *
     * <p><b>不能直接抛。</b>应用每次启动都上报，抛异常会让"重启应用"
     * 变成一个需要人工干预的事件。
     */
    @Insert("""
            INSERT IGNORE INTO iam_permission_pending
              (tenant_id, app_code, code, label, kind, parent_code, `sensitive`, status)
            VALUES
              (#{tenant}, #{appCode}, #{code}, #{label}, #{kind}, #{parentCode},
               #{sensitive}, 'PENDING')
            """)
    int insertPending(@Param("tenant") String tenant,
                      @Param("appCode") String appCode,
                      @Param("code") String code,
                      @Param("label") String label,
                      @Param("kind") String kind,
                      @Param("parentCode") String parentCode,
                      @Param("sensitive") boolean sensitive);

    /**
     * 已拒绝的码再次上报时，重新变成待审核。
     *
     * <p>为什么需要：管理员拒绝了一个码，应用改好之后重新上报——如果
     * 还是 REJECTED，它永远进不来。而"应用改好了"这件事只有重新上报
     * 能表达。
     *
     * <p>但 {@code INSERT IGNORE} 撞的是 PENDING 的唯一键，不撞 REJECTED 的。
     * 所以要先删掉旧的 REJECTED 记录，否则会插出第二条同码记录。
     */
    @Delete("""
            DELETE FROM iam_permission_pending
            WHERE tenant_id = #{tenant} AND code = #{code} AND status = 'REJECTED'
            """)
    int deleteRejected(@Param("tenant") String tenant, @Param("code") String code);

    @Update("""
            UPDATE iam_permission_pending
            SET status = #{status}, reviewed_at = NOW(), reviewed_by = #{reviewedBy}
            WHERE tenant_id = #{tenant} AND id = #{id} AND status = 'PENDING'
            """)
    int review(@Param("tenant") String tenant,
               @Param("id") long id,
               @Param("status") String status,
               @Param("reviewedBy") String reviewedBy);

    @Select("""
            SELECT COUNT(*) FROM iam_permission_pending
            WHERE tenant_id = #{tenant} AND status = 'PENDING'
            """)
    long countPending(@Param("tenant") String tenant);
}
