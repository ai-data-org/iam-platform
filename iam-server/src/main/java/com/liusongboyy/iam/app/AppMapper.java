package com.liusongboyy.iam.app;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * {@code iam_app} 的读写。
 *
 * <p>insert 用 Map 参数是为了回填自增主键——MyBatis 的 {@code keyProperty}
 * 只能写入可变对象，而本项目的行模型习惯用 record。
 */
@Mapper
public interface AppMapper {

    /**
     * 全部应用，按 id 排序。
     *
     * <p>直接 join {@code oauth2_registered_client} 取客户端的当前状态：
     * 客户端被停用（或从库里消失）时，应用列表要反映真实情况，
     * 而不是只看 {@code iam_app.enabled} 那一列——两处状态不一致时，
     * 以**协议层的事实**为准。
     *
     * <p>只查表里真实存在的列——{@link AppRow} 是构造器映射的，
     * 多一个字段就会在运行时抛 {@code Constructor auto-mapping failed}。
     */
    @Select("""
            SELECT a.id, a.app_code AS appCode, a.name, a.description,
                   a.entry_url AS entryUrl,
                   a.app_type AS appType, a.client_id AS clientId,
                   a.enabled, a.owner, a.created_at AS createdAt,
                   a.nav_json AS navJson
            FROM iam_app a
            WHERE a.tenant_id = #{tenant}
            ORDER BY a.id
            """)
    List<AppRow> selectAll(@Param("tenant") String tenant);

    @Select("""
            SELECT a.id, a.app_code AS appCode, a.name, a.description,
                   a.entry_url AS entryUrl,
                   a.app_type AS appType, a.client_id AS clientId,
                   a.enabled, a.owner, a.created_at AS createdAt,
                   a.nav_json AS navJson
            FROM iam_app a
            WHERE a.tenant_id = #{tenant} AND a.id = #{id}
            """)
    AppRow selectById(@Param("tenant") String tenant, @Param("id") long id);

    /**
     * 分页列表。
     *
     * <p>关键字搜应用名、编码、说明、负责人与客户端 id：管理员找应用时，
     * 记得住的多半是名字，但排查问题时手上往往只有一个 client_id。
     *
     * <p>{@code enabled} 为 null 表示不筛。**不能传 boolean**——那样
     * "全部状态"就没法表达，而默认落在"只看启用的"上会让人以为
     * 停用的应用被删了。
     *
     * <p>不含内置客户端：那些不在 {@code iam_app} 里，由
     * {@code AdminAppService} 合并进来，按同样的筛选条件在内存里过滤。
     */
    @Select("""
            <script>
            SELECT a.id, a.app_code AS appCode, a.name, a.description,
                   a.entry_url AS entryUrl,
                   a.app_type AS appType, a.client_id AS clientId,
                   a.enabled, a.owner, a.created_at AS createdAt,
                   a.nav_json AS navJson
            FROM iam_app a
            WHERE a.tenant_id = #{tenant}
            <if test="appType != null"> AND a.app_type = #{appType} </if>
            <if test="enabled != null"> AND a.enabled = #{enabled} </if>
            <if test="like != null">
                AND (a.name LIKE #{like} ESCAPE '!'
                     OR a.app_code LIKE #{like} ESCAPE '!'
                     OR a.description LIKE #{like} ESCAPE '!'
                     OR a.owner LIKE #{like} ESCAPE '!'
                     OR a.client_id LIKE #{like} ESCAPE '!')
            </if>
            ORDER BY a.id
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AppRow> selectPage(@Param("tenant") String tenant,
                            @Param("appType") String appType,
                            @Param("enabled") Boolean enabled,
                            @Param("like") String like,
                            @Param("limit") int limit,
                            @Param("offset") long offset);

    /** 与 {@link #selectPage} 同一套条件。 */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM iam_app a
            WHERE a.tenant_id = #{tenant}
            <if test="appType != null"> AND a.app_type = #{appType} </if>
            <if test="enabled != null"> AND a.enabled = #{enabled} </if>
            <if test="like != null">
                AND (a.name LIKE #{like} ESCAPE '!'
                     OR a.app_code LIKE #{like} ESCAPE '!'
                     OR a.description LIKE #{like} ESCAPE '!'
                     OR a.owner LIKE #{like} ESCAPE '!'
                     OR a.client_id LIKE #{like} ESCAPE '!')
            </if>
            </script>
            """)
    long countPage(@Param("tenant") String tenant,
                   @Param("appType") String appType,
                   @Param("enabled") Boolean enabled,
                   @Param("like") String like);

    /**
     * 顶部统计（只算 {@code iam_app} 里的应用）。
     *
     * <p>内置客户端不计入：它们由配置创建，没有"停用"这个动作，
     * 混进"启用 / 停用"两个数字里会让合计对不上。
     */
    @Select("""
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(a.enabled = 1), 0) AS enabled,
                   COALESCE(SUM(a.enabled = 0), 0) AS disabled,
                   (SELECT COUNT(DISTINCT a2.owner) FROM iam_app a2
                     WHERE a2.tenant_id = #{tenant}
                       AND a2.owner IS NOT NULL AND a2.owner <> '') AS owners
            FROM iam_app a
            WHERE a.tenant_id = #{tenant}
            """)
    AppStatsRow selectStats(@Param("tenant") String tenant);

    /** 应用列表顶部的四个数字。 */
    record AppStatsRow(long total, long enabled, long disabled, long owners) {
    }

    @Select("""
            SELECT COUNT(*) FROM iam_app
            WHERE tenant_id = #{tenant} AND app_code = #{appCode}
            """)
    long countByCode(@Param("tenant") String tenant, @Param("appCode") String appCode);

    /**
     * 已经登记在 {@code iam_app} 里的 client_id。
     *
     * <p>内置客户端列表要跳过它们，否则同一个客户端会以「托管应用」和
     * 「内置客户端」两种身份各出现一次。分页之后不能从当前页推断——
     * 被占用的客户端可能在别的页上——所以单独查一列。
     */
    @Select("""
            SELECT client_id FROM iam_app
            WHERE tenant_id = #{tenant}
              AND client_id IS NOT NULL AND client_id <> ''
            """)
    List<String> selectClaimedClientIds(@Param("tenant") String tenant);

    @Insert("""
            INSERT INTO iam_app (tenant_id, app_code, name, description, entry_url,
                                 app_type, client_id, enabled, owner)
            VALUES (#{tenant}, #{appCode}, #{name}, #{description}, #{entryUrl},
                    #{appType}, #{clientId}, #{enabled}, #{owner})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Map<String, Object> params);

    /**
     * 更新应用。
     *
     * <p><b>{@code app_code} 不在语句里</b>：它是权限码前缀，改了等于该应用
     * 所有已分配的权限全部失效，而且失效得很安静。要改只能删了重建。
     */
    @Update("""
            UPDATE iam_app
            SET name = #{name}, description = #{description},
                entry_url = #{entryUrl},
                app_type = #{appType},
                enabled = #{enabled}, owner = #{owner}
            WHERE id = #{id} AND tenant_id = #{tenant}
            """)
    int update(@Param("tenant") String tenant,
               @Param("id") long id,
               @Param("name") String name,
               @Param("description") String description,
               @Param("entryUrl") String entryUrl,
               @Param("appType") String appType,
               @Param("enabled") boolean enabled,
               @Param("owner") String owner);

    @Update("""
            UPDATE iam_app SET enabled = #{enabled}
            WHERE id = #{id} AND tenant_id = #{tenant}
            """)
    int updateEnabled(@Param("tenant") String tenant,
                      @Param("id") long id,
                      @Param("enabled") boolean enabled);

    /** 保存应用上报的导航。由 {@code AdminNavService.saveNav} 调用。 */
    @Update("""
            UPDATE iam_app SET nav_json = #{navJson}
            WHERE tenant_id = #{tenant} AND app_code = #{appCode}
            """)
    int updateNavJson(@Param("tenant") String tenant,
                      @Param("appCode") String appCode,
                      @Param("navJson") String navJson);

    /** 记录一次权限上报。管理台据此显示"最后上报时间"。 */
    @Update("""
            UPDATE iam_app SET last_report_at = NOW()
            WHERE id = #{id} AND tenant_id = #{tenant}
            """)
    int touchLastReport(@Param("tenant") String tenant, @Param("id") long id);

    @Delete("DELETE FROM iam_app WHERE id = #{id} AND tenant_id = #{tenant}")
    int deleteById(@Param("tenant") String tenant, @Param("id") long id);

    /** 这个应用下的角色数。阶段 3 加了 {@code iam_role.app_code} 之后才有意义。 */
    @Select("""
            SELECT COUNT(*) FROM iam_role
            WHERE tenant_id = #{tenant} AND code LIKE CONCAT(#{appCode}, '.%')
            """)
    long countRolesByCodePrefix(@Param("tenant") String tenant,
                                @Param("appCode") String appCode);

    /**
     * 这个客户端是否签发过令牌。
     *
     * <p>删除前的判据。已经签出去的令牌在 {@code oauth2_authorization} 里
     * 还挂着 {@code registered_client_id}——删了客户端会让内省查不到主体，
     * 表现是「用户突然全部 401」，而原因完全看不出来。
     *
     * <p>{@code principal_name} 对 client_credentials 是 client_id 本身，
     * 所以这里按 {@code registered_client_id} 查（那是客户端的主键 id，
     * 不是 client_id 字符串）。
     */
    @Select("""
            SELECT COUNT(*) FROM oauth2_authorization
            WHERE registered_client_id = #{registeredClientId}
            """)
    long countAuthorizations(@Param("registeredClientId") String registeredClientId);
}
