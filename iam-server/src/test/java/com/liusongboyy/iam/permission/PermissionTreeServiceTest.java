package com.liusongboyy.iam.permission;

import com.liusongboyy.iam.config.IamProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 权限树：从库里的扁平列表组装成树。
 *
 * <h2>建树是最容易出错的一环</h2>
 *
 * <p>上报上来的顺序不可控（应用可能先报子后报父），parent 可能指向
 * 一个不存在的码（应用删了父节点但没删子节点）。这两种情况处理错了
 * 的表现都是"权限从配置界面消失"，而消失不报错。
 */
class PermissionTreeServiceTest {

    private PermissionMapper permissions;
    private PermissionTreeService service;

    @BeforeEach
    void setUp() {
        permissions = mock(PermissionMapper.class);
        service = new PermissionTreeService(permissions, new IamProperties());
    }

    private static PermissionRow row(long id, String code, String kind, String parent) {
        return new PermissionRow(id, code.split("\\.")[0], code, "标签-" + code,
                kind, parent, false, (int) id, null);
    }

    @Test
    @DisplayName("★ 子节点先于父节点上报也能建对树")
    void buildsTreeRegardlessOfOrder() {
        // 故意把子节点放前面
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(3, "ask.admin.models.write", "ACTION", "ask.admin.models"),
                row(2, "ask.admin.models", "PAGE", "ask.admin"),
                row(1, "ask.admin", "MODULE", null)));

        var tree = service.tree();

        // 顶层是**应用**，不是模块
        assertThat(tree).hasSize(1);
        assertThat(tree.get(0).code()).isEqualTo("ask");
        assertThat(tree.get(0).kind()).isEqualTo(PermissionCatalog.Kind.MODULE);
        // 应用分组名不再写死在平台代码里：非 iam 的就是 appCode 本身
        assertThat(tree.get(0).label()).isEqualTo("ask");

        // 应用下面是模块
        var admin = tree.get(0).children();
        assertThat(admin).hasSize(1);
        assertThat(admin.get(0).code()).isEqualTo("ask.admin");
        assertThat(admin.get(0).children().get(0).code()).isEqualTo("ask.admin.models");
        assertThat(admin.get(0).children().get(0).children())
                .extracting(PermissionCatalog.Node::code)
                .containsExactly("ask.admin.models.write");
    }

    @Test
    @DisplayName("★ 同一应用下的多个模块归到**一个**应用节点下")
    void modulesOfSameAppGroupedTogether() {
        // 这是修复前的问题：ask 的「问数管理台」与「问数页」在树里并列，
        // 管理员看不出它们同属一个应用
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(1, "ask.admin", "MODULE", null),
                row(2, "ask.ui", "MODULE", null),
                row(3, "iam", "MODULE", null)));

        var tree = service.tree();

        assertThat(tree).extracting(PermissionCatalog.Node::code)
                .as("顶层按应用分，只有 ask 与 iam 两个")
                .containsExactlyInAnyOrder("ask", "iam");

        var ask = tree.stream().filter(n -> n.code().equals("ask")).findFirst().orElseThrow();
        assertThat(ask.children()).extracting(PermissionCatalog.Node::code)
                .as("ask 的两个模块收在同一个应用节点下")
                .containsExactlyInAnyOrder("ask.admin", "ask.ui");
    }

    @Test
    @DisplayName("★ 应用级节点不可勾选（勾一个应用没有语义）")
    void appNodeNotSelectable() {
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(1, "ask.admin", "MODULE", null),
                row(2, "ask.admin.models", "PAGE", "ask.admin")));

        assertThat(service.allCodes())
                .as("appCode 本身不该出现在可勾选集合里")
                .doesNotContain("ask")
                .contains("ask.admin.models");
    }

    @Test
    @DisplayName("★ parent 指向不存在的码 → 当根节点，不丢弃")
    void orphanBecomesRoot() {
        // 应用删了父节点但没删子节点——上报代码有 bug
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(1, "ask.admin.models", "PAGE", "ask.gone")));

        var tree = service.tree();

        assertThat(tree)
                .as("丢弃会让它从配置界面消失，而管理员会以为权限没了")
                .hasSize(1);
        // 应用 → 孤儿子节点（它自己成了模块层）
        assertThat(tree.get(0).code()).isEqualTo("ask");
        assertThat(tree.get(0).children())
                .extracting(PermissionCatalog.Node::code)
                .containsExactly("ask.admin.models");
    }

    @Test
    @DisplayName("★ MODULE 不进可勾选集合（勾一个分组没有语义）")
    void moduleNotSelectable() {
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(1, "ask.admin", "MODULE", null),
                row(2, "ask.admin.models", "PAGE", "ask.admin")));

        assertThat(service.allCodes())
                .containsExactly("ask.admin.models")
                .doesNotContain("ask.admin");
    }

    @Test
    @DisplayName("★ 补父级：勾了动作要能看见它所属的页面")
    void withParentsAddsAncestors() {
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(1, "ask.admin", "MODULE", null),
                row(2, "ask.admin.models", "PAGE", "ask.admin"),
                row(3, "ask.admin.models.write", "ACTION", "ask.admin.models")));

        assertThat(service.withParents(java.util.Set.of("ask.admin.models.write")))
                .containsExactlyInAnyOrder(
                        "ask.admin.models.write", "ask.admin.models", "ask.admin");
    }

    @Test
    @DisplayName("★ 缓存：5 秒内只查一次库")
    void cachesWithinTtl() {
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(1, "ask.admin", "MODULE", null)));

        service.tree();
        service.tree();
        service.allCodes();

        verify(permissions, times(1)).selectActive(anyString());
    }

    @Test
    @DisplayName("★ invalidate 之后重新查（审核通过后要立刻生效）")
    void invalidateForcesReload() {
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(1, "ask.admin", "MODULE", null)));

        service.tree();
        service.invalidate();
        service.tree();

        verify(permissions, times(2)).selectActive(anyString());
    }

    @Test
    @DisplayName("已下线的码不出现在树里")
    void retiredExcluded() {
        // selectActive 的 SQL 已经过滤了 retired_at，这里验证的是服务层不额外引入
        when(permissions.selectActive(anyString())).thenReturn(List.of(
                row(1, "ask.admin", "MODULE", null)));

        assertThat(service.allCodes()).isEmpty();
        assertThat(service.tree()).hasSize(1);
    }
}
