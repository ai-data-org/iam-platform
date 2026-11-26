package com.liusongboyy.iam.admin;

import com.liusongboyy.iam.common.PagedResult;
import com.liusongboyy.iam.config.IamProperties;
import com.liusongboyy.iam.role.RoleMapper;
import com.liusongboyy.iam.role.RoleRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 角色列表的分页与筛选。
 *
 * <p>重点与用户页一致：**筛选条件要原样透传到 SQL**。转义漏了的表现是
 * 管理员搜 "100%" 时看到全部角色，很像"搜索坏了"；分类非法时要报错而不是
 * 静默忽略——那会让界面显示"全部"却少了角色。
 */
class AdminRoleServiceTest {

    private RoleMapper roles;
    private AdminRoleService service;

    @BeforeEach
    void setUp() {
        roles = mock(RoleMapper.class);
        service = new AdminRoleService(roles, new IamProperties());
    }

    private static RoleRow row(long id, String code) {
        return new RoleRow(id, "t_default", code, code, "DATA", null, true, 0);
    }

    @Test
    @DisplayName("分页：size 超上限夹到 200，页码越界回到最后一页")
    void listClampsSizeAndFallsBackToLastPage() {
        when(roles.countPage("t_default", null, null)).thenReturn(250L);
        when(roles.selectPage("t_default", null, null, 200, 200L)).thenReturn(List.of());

        PagedResult<RoleRow> page = service.list(9, 5000, null, null);

        assertThat(page.total()).isEqualTo(250L);
        assertThat(page.size()).isEqualTo(200);
        assertThat(page.page()).isEqualTo(2);
        verify(roles).selectPage("t_default", null, null, 200, 200L);
    }

    @Test
    @DisplayName("零结果时不去查列表页")
    void listEmptySkipsPageQuery() {
        when(roles.countPage(anyString(), any(), any())).thenReturn(0L);

        PagedResult<RoleRow> page = service.list(3, 20, "查无此角色", null);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
        verify(roles, never()).selectPage(anyString(), any(), any(), anyInt(), anyLong());
    }

    @Test
    @DisplayName("★ 关键字里的 % 与 _ 是字面量，不是通配符")
    void keywordWildcardsAreEscaped() {
        when(roles.countPage(anyString(), any(), any())).thenReturn(0L);

        service.list(1, 20, "100%_off", null);

        verify(roles).countPage("t_default", null, "%100!%!_off%");
    }

    @Test
    @DisplayName("分类筛选透传，且大小写归一")
    void categoryFilterIsNormalized() {
        when(roles.countPage(anyString(), any(), any())).thenReturn(0L);

        service.list(1, 20, null, "admin");

        verify(roles).countPage("t_default", "ADMIN", null);
    }

    @Test
    @DisplayName("非法分类直接报错，而不是静默显示全部")
    void invalidCategoryFilterRejected() {
        assertThatThrownBy(() -> service.list(1, 20, null, "ROOT"))
                .isInstanceOf(IamAdminException.class)
                .hasMessageContaining("角色分类只能是");
    }

    @Test
    @DisplayName("顶部统计原样转出")
    void statsPassThrough() {
        when(roles.selectStats("t_default"))
                .thenReturn(new RoleMapper.RoleStatsRow(4, 3, 1, 2));

        AdminRoleService.RoleStats stats = service.stats();

        assertThat(stats.total()).isEqualTo(4);
        assertThat(stats.enabled()).isEqualTo(3);
        assertThat(stats.disabled()).isEqualTo(1);
        assertThat(stats.configured()).isEqualTo(2);
    }

    @Test
    @DisplayName("update 按 id 直查，不再全表扫")
    void updateSelectsById() {
        when(roles.selectById("t_default", 7L)).thenReturn(null);

        assertThatThrownBy(() -> service.update(7L,
                new AdminInputs.RoleUpdate("新名", null, null, null)))
                .isInstanceOf(IamAdminException.class)
                .hasMessageContaining("角色不存在");
    }
}
