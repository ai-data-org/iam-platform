package com.liusongboyy.iam.role;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface RoleMapper {

    @Select("""
            SELECT id, tenant_id AS tenantId, code, name, category, description, enabled,
                   (SELECT COUNT(*) FROM iam_role_permission p WHERE p.role_id = r.id)
                       AS permissionCount
            FROM iam_role r
            WHERE tenant_id = #{tenant}
            ORDER BY category, id
            """)
    List<RoleRow> selectAll(@Param("tenant") String tenant);

    @Select("""
            SELECT id, tenant_id AS tenantId, code, name, category, description, enabled,
                   (SELECT COUNT(*) FROM iam_role_permission p WHERE p.role_id = r.id)
                       AS permissionCount
            FROM iam_role r
            WHERE tenant_id = #{tenant} AND code = #{code}
            """)
    RoleRow selectByCode(@Param("tenant") String tenant, @Param("code") String code);

    @Select("""
            SELECT id, tenant_id AS tenantId, code, name, category, description, enabled,
                   (SELECT COUNT(*) FROM iam_role_permission p WHERE p.role_id = r.id)
                       AS permissionCount
            FROM iam_role r
            WHERE tenant_id = #{tenant} AND id = #{id}
            """)
    RoleRow selectById(@Param("tenant") String tenant, @Param("id") long id);

    /**
     * 角色分页列表。
     *
     * <p>关键字同时搜角色码、名称、说明——管理台搜角色时，凭记忆敲 code
     * 和凭印象敲中文名都是常见路径，只支持一种就等于搜不到。
     *
     * <p>分类筛选的是 {@code category}（ADMIN/DATA/FUNCTION）。它是一个
     * **权限语义**而不是展示标签，误筛会让人以为某类角色不存在。
     *
     * <p>排序沿用 {@link #selectAll}：{@code category, id}。切页时顺序必须稳定，
     * 否则同一条记录可能在两页都出现。
     */
    @Select("""
            <script>
            SELECT id, tenant_id AS tenantId, code, name, category, description, enabled,
                   (SELECT COUNT(*) FROM iam_role_permission p WHERE p.role_id = r.id)
                       AS permissionCount
            FROM iam_role r
            WHERE tenant_id = #{tenant}
            <if test="category != null"> AND category = #{category} </if>
            <if test="like != null">
                AND (code LIKE #{like} ESCAPE '!'
                     OR name LIKE #{like} ESCAPE '!'
                     OR description LIKE #{like} ESCAPE '!')
            </if>
            ORDER BY category, id
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RoleRow> selectPage(@Param("tenant") String tenant,
                             @Param("category") String category,
                             @Param("like") String like,
                             @Param("limit") int limit,
                             @Param("offset") long offset);

    /** 与 {@link #selectPage} 同一套条件。条件写两遍是为了让两条 SQL 各自可读。 */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM iam_role r
            WHERE tenant_id = #{tenant}
            <if test="category != null"> AND category = #{category} </if>
            <if test="like != null">
                AND (code LIKE #{like} ESCAPE '!'
                     OR name LIKE #{like} ESCAPE '!'
                     OR description LIKE #{like} ESCAPE '!')
            </if>
            </script>
            """)
    long countPage(@Param("tenant") String tenant,
                   @Param("category") String category,
                   @Param("like") String like);

    /**
     * 顶部统计（全量口径，不随筛选变化）。
     *
     * <p>「启用中 / 已停用」是管理员最常扫的两个数；{@code configured}
     * 是配了功能权限的角色数——它回答"有多少角色真的在起作用"，
     * 一个没配权限的角色只是挂在人身上的标签。
     *
     * <p>与列表分开一条聚合查询，避免翻页时重复算全量。
     */
    @Select("""
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(r.enabled = 1), 0) AS enabled,
                   COALESCE(SUM(r.enabled = 0), 0) AS disabled,
                   COALESCE(SUM((SELECT COUNT(*) FROM iam_role_permission p
                                  WHERE p.role_id = r.id) > 0), 0) AS configured
            FROM iam_role r
            WHERE r.tenant_id = #{tenant}
            """)
    RoleStatsRow selectStats(@Param("tenant") String tenant);

    /** 角色列表顶部的四个数字。 */
    record RoleStatsRow(long total, long enabled, long disabled, long configured) {
    }

    @Insert("""
            INSERT INTO iam_role (tenant_id, code, name, category, description, enabled)
            VALUES (#{tenant}, #{code}, #{name}, #{category}, #{description}, #{enabled})
            """)
    int insertRole(@Param("tenant") String tenant,
                   @Param("code") String code,
                   @Param("name") String name,
                   @Param("category") String category,
                   @Param("description") String description,
                   @Param("enabled") boolean enabled);

    /** code 不在更新语句里：角色码是不可变的。 */
    @Update("""
            UPDATE iam_role
            SET name = #{name}, category = #{category},
                description = #{description}, enabled = #{enabled}
            WHERE id = #{id}
            """)
    int updateRole(@Param("id") long id,
                   @Param("name") String name,
                   @Param("category") String category,
                   @Param("description") String description,
                   @Param("enabled") boolean enabled);
}
