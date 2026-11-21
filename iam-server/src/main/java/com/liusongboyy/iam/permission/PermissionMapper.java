package com.liusongboyy.iam.permission;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * {@code iam_permission} 的读写。
 *
 * <p>insert 用 Map 参数是为了回填自增主键——MyBatis 的 {@code keyProperty}
 * 只能写入可变对象，而本项目的行模型习惯用 record。
 */
@Mapper
public interface PermissionMapper {

    /**
     * 全部**未下线**的权限项。
     *
     * <p>{@code ORDER BY app_code, sort_no, code}：排序与界面的分组顺序一致。
     * 不按 id 排是因为 id 取决于插入顺序，而插入顺序取决于上报顺序——
     * 那个顺序对管理员没有意义。
     */
    @Select("""
            SELECT id, app_code AS appCode, code, label, kind,
                   parent_code AS parentCode, `sensitive`, sort_no AS sortNo,
                   retired_at AS retiredAt
            FROM iam_permission
            WHERE tenant_id = #{tenant} AND retired_at IS NULL
            ORDER BY app_code, sort_no, code
            """)
    List<PermissionRow> selectActive(@Param("tenant") String tenant);

    @Select("""
            SELECT id, app_code AS appCode, code, label, kind,
                   parent_code AS parentCode, `sensitive`, sort_no AS sortNo,
                   retired_at AS retiredAt
            FROM iam_permission
            WHERE tenant_id = #{tenant}
            ORDER BY app_code, sort_no, code
            """)
    List<PermissionRow> selectAll(@Param("tenant") String tenant);

    @Select("""
            SELECT id, app_code AS appCode, code, label, kind,
                   parent_code AS parentCode, `sensitive`, sort_no AS sortNo,
                   retired_at AS retiredAt
            FROM iam_permission
            WHERE tenant_id = #{tenant} AND code = #{code}
            """)
    PermissionRow selectByCode(@Param("tenant") String tenant, @Param("code") String code);

    @Select("""
            SELECT COUNT(*) FROM iam_permission
            WHERE tenant_id = #{tenant} AND code = #{code}
            """)
    long countByCode(@Param("tenant") String tenant, @Param("code") String code);

    @Insert("""
            INSERT INTO iam_permission
              (tenant_id, app_code, code, label, kind, parent_code, `sensitive`, sort_no)
            VALUES
              (#{tenant}, #{appCode}, #{code}, #{label}, #{kind}, #{parentCode},
               #{sensitive}, #{sortNo})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Map<String, Object> params);

    /** 只改展示字段。{@code code} 与 {@code app_code} 不可变。 */
    @Update("""
            UPDATE iam_permission
            SET label = #{label}, kind = #{kind}, parent_code = #{parentCode},
                `sensitive` = #{sensitive}
            WHERE tenant_id = #{tenant} AND code = #{code}
            """)
    int updateMeta(@Param("tenant") String tenant,
                   @Param("code") String code,
                   @Param("label") String label,
                   @Param("kind") String kind,
                   @Param("parentCode") String parentCode,
                   @Param("sensitive") boolean sensitive);

    /**
     * 标记下线。
     *
     * <p><b>不删除。</b>角色上还挂着它，直接删会让角色的权限静默消失——
     * 那是最难查的一类问题。下线后它不再出现在配置界面，但已授予的仍然生效，
     * 管理员要自己决定是否从角色上摘掉。
     */
    @Update("""
            UPDATE iam_permission SET retired_at = NOW()
            WHERE tenant_id = #{tenant} AND code = #{code} AND retired_at IS NULL
            """)
    int retire(@Param("tenant") String tenant, @Param("code") String code);

    /** 恢复上线（下错了可以撤回）。 */
    @Update("""
            UPDATE iam_permission SET retired_at = NULL
            WHERE tenant_id = #{tenant} AND code = #{code}
            """)
    int unretire(@Param("tenant") String tenant, @Param("code") String code);

    /** 某应用下未下线的权限码。上报时用来判断"哪些码这次没上报"。 */
    @Select("""
            SELECT code FROM iam_permission
            WHERE tenant_id = #{tenant} AND app_code = #{appCode} AND retired_at IS NULL
            """)
    List<String> selectActiveCodesByApp(@Param("tenant") String tenant,
                                        @Param("appCode") String appCode);
}
