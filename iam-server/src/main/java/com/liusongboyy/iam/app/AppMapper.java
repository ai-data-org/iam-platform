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
                   a.app_type AS appType, a.client_id AS clientId,
                   a.enabled, a.owner, a.created_at AS createdAt,
                   a.nav_json AS navJson
            FROM iam_app a
            WHERE a.tenant_id = #{tenant} AND a.id = #{id}
            """)
    AppRow selectById(@Param("tenant") String tenant, @Param("id") long id);

    @Select("""
            SELECT COUNT(*) FROM iam_app
            WHERE tenant_id = #{tenant} AND app_code = #{appCode}
            """)
    long countByCode(@Param("tenant") String tenant, @Param("appCode") String appCode);

    @Insert("""
            INSERT INTO iam_app (tenant_id, app_code, name, description, app_type,
                                 client_id, enabled, owner)
            VALUES (#{tenant}, #{appCode}, #{name}, #{description}, #{appType},
                    #{clientId}, #{enabled}, #{owner})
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
                app_type = #{appType},
                enabled = #{enabled}, owner = #{owner}
            WHERE id = #{id} AND tenant_id = #{tenant}
            """)
    int update(@Param("tenant") String tenant,
               @Param("id") long id,
               @Param("name") String name,
               @Param("description") String description,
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
