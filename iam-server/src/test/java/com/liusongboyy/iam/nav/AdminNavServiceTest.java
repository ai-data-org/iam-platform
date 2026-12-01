package com.liusongboyy.iam.nav;

import com.liusongboyy.iam.admin.IamAdminException;
import com.liusongboyy.iam.app.AppMapper;
import com.liusongboyy.iam.app.AppRow;
import com.liusongboyy.iam.config.IamProperties;
import com.liusongboyy.iam.permission.PermissionTreeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理台导航的合并与过滤。
 *
 * <h2>最要命的一种失败</h2>
 *
 * <p>「导航里看得见、点进去被弹回」。所以服务端过滤用的判据必须与
 * 前端路由守卫、与后端的 {@code @perm} 是同一份。
 *
 * <p>另一个失败是「导航项指向不存在的权限码 → 它永远不显示」，
 * 而管理员会以为"这个应用没有那个页面"。所以上报时校验。
 */
class AdminNavServiceTest {

    private AppMapper apps;
    private PermissionTreeService tree;
    private AdminNavService service;

    private static final Set<String> KNOWN = Set.of(
            "iam.users", "iam.orgs", "iam.roles", "iam.apps", "iam.permissions.review",
            "ask.admin.models", "ask.admin.domains", "ask.admin.datasources");

    private static AppRow app(String appCode, String navJson) {
        return new AppRow(1L, appCode, appCode, null, null, "WEB_APP", null,
                true, null, LocalDateTime.now(), navJson);
    }

    @BeforeEach
    void setUp() {
        apps = mock(AppMapper.class);
        tree = mock(PermissionTreeService.class);
        when(tree.allCodes()).thenReturn(KNOWN);
        service = new AdminNavService(apps, tree, new IamProperties());
    }

    @Nested
    @DisplayName("合并")
    class Merge {

        @Test
        @DisplayName("★ IAM 自己的导航不依赖上报，始终在最前")
        void iamNavIsBuiltin() {
            when(apps.selectAll(anyString())).thenReturn(List.of());

            var sections = service.navFor(KNOWN);

            assertThat(sections).hasSize(1);
            assertThat(sections.get(0).appCode()).isEqualTo("iam");
            assertThat(sections.get(0).label()).isEqualTo("平台");
            assertThat(sections.get(0).items()).hasSize(5);
        }

        @Test
        @DisplayName("★ 应用上报的导航追加在后面")
        void appNavAppended() {
            when(apps.selectAll(anyString())).thenReturn(List.of(app("ask", """
                    {"sections":[{"label":"问数","items":[
                      {"label":"模型","path":"/app/admin/models",
                       "permission":"ask.admin.models","anyPermission":[]}
                    ]}]}
                    """)));

            var sections = service.navFor(KNOWN);

            assertThat(sections).hasSize(2);
            assertThat(sections.get(1).appCode()).isEqualTo("ask");
            assertThat(sections.get(1).label()).isEqualTo("问数");
            assertThat(sections.get(1).items()).extracting(NavItem::label)
                    .containsExactly("模型");
        }

        @Test
        @DisplayName("★ 停用的应用不出现在导航里")
        void disabledAppExcluded() {
            AppRow disabled = new AppRow(2L, "ask", "问数", null, null, "WEB_APP", null,
                    false, null, LocalDateTime.now(), """
                    {"sections":[{"label":"问数","items":[
                      {"label":"模型","path":"/app/admin/models",
                       "permission":"ask.admin.models","anyPermission":[]}]}]}
                    """);
            when(apps.selectAll(anyString())).thenReturn(List.of(disabled));

            assertThat(service.navFor(KNOWN))
                    .extracting(NavSection::appCode)
                    .containsExactly("iam");
        }

        @Test
        @DisplayName("★ iam 应用即使上报了导航也忽略（避免两份来源）")
        void iamReportIsIgnored() {
            when(apps.selectAll(anyString())).thenReturn(List.of(app("iam", """
                    {"sections":[{"label":"假的","items":[
                      {"label":"x","path":"/x","permission":"iam.users","anyPermission":[]}
                    ]}]}
                    """)));

            var sections = service.navFor(KNOWN);

            assertThat(sections).hasSize(1);
            assertThat(sections.get(0).label())
                    .as("内置导航优先——两份来源会让'改哪一份生效'变成没有答案的问题")
                    .isEqualTo("平台");
        }

        @Test
        @DisplayName("坏 JSON 不抛，只是跳过那个应用")
        void badJsonIsSkipped() {
            when(apps.selectAll(anyString())).thenReturn(List.of(app("ask", "{不是 JSON")));

            assertThat(service.navFor(KNOWN))
                    .as("一个应用上报了坏 JSON 不该让所有人都看不到导航")
                    .hasSize(1);
        }
    }

    @Nested
    @DisplayName("权限过滤")
    class Filtering {

        @Test
        @DisplayName("★ 只有 models 权限 → 只看到模型与用量")
        void filtersBySinglePermission() {
            when(apps.selectAll(anyString())).thenReturn(List.of(app("ask", """
                    {"sections":[{"label":"问数","items":[
                      {"label":"模型","path":"/app/admin/models",
                       "permission":"ask.admin.models","anyPermission":[]},
                      {"label":"数据源","path":"/app/admin/datasources",
                       "permission":"ask.admin.datasources","anyPermission":[]},
                      {"label":"用量","path":"/app/admin/cost",
                       "permission":null,
                       "anyPermission":["ask.admin.models","ask.admin.domains"]}
                    ]}]}
                    """)));

            var sections = service.navFor(Set.of("ask.admin.models"));

            // 只有 ask 那一组——iam 组的项一个都没有权限，整组被剔除
            assertThat(sections).hasSize(1);
            assertThat(sections.get(0).appCode()).isEqualTo("ask");
            assertThat(sections.get(0).items()).extracting(NavItem::label)
                    .containsExactly("模型", "用量");
        }

        @Test
        @DisplayName("★ anyPermission：任一即可")
        void anyPermissionIsOr() {
            var item = new NavItem("用量", "/app/admin/cost", null,
                    List.of("ask.admin.models", "ask.admin.domains"));

            assertThat(item.visibleTo(Set.of("ask.admin.models"))).isTrue();
            assertThat(item.visibleTo(Set.of("ask.admin.domains"))).isTrue();
            assertThat(item.visibleTo(Set.of("ask.admin.datasources"))).isFalse();
            assertThat(item.visibleTo(Set.of())).isFalse();
        }

        @Test
        @DisplayName("★ 没有 ask 权限 → 不出现问数分组")
        void noPermissionNoSection() {
            when(apps.selectAll(anyString())).thenReturn(List.of(app("ask", """
                    {"sections":[{"label":"问数","items":[
                      {"label":"模型","path":"/app/admin/models",
                       "permission":"ask.admin.models","anyPermission":[]}]}]}
                    """)));

            assertThat(service.navFor(Set.of("iam.users")))
                    .extracting(NavSection::appCode)
                    .containsExactly("iam");
        }

        @Test
        @DisplayName("★ 空分组被剔除（有标题没项比不显示更困惑）")
        void emptySectionRemoved() {
            when(apps.selectAll(anyString())).thenReturn(List.of(app("ask", """
                    {"sections":[{"label":"问数","items":[
                      {"label":"模型","path":"/app/admin/models",
                       "permission":"ask.admin.models","anyPermission":[]}]}]}
                    """)));

            // ask 分组没有可见项 → 整组不出现
            assertThat(service.navFor(Set.of("iam.users")))
                    .extracting(NavSection::label)
                    .doesNotContain("问数");
        }

        @Test
        @DisplayName("无任何权限 → 空列表，不是异常")
        void noPermissionAtAll() {
            when(apps.selectAll(anyString())).thenReturn(List.of());

            assertThat(service.navFor(Set.of())).isEmpty();
        }
    }

    @Nested
    @DisplayName("上报校验")
    class Validation {

        private NavReport report(NavItem... items) {
            return new NavReport(List.of(new NavReport.Section("问数", List.of(items))));
        }

        @Test
        @DisplayName("★ 首次上报：码还在待审核 → 出现在本次上报里就放行")
        void acceptsCodeFromCurrentReport() {
            // 主表里没有 guard.*（首次接入，全在 pending）
            var r = report(new NavItem("事件", "/app/incidents",
                    "guard.alert.view", null));

            service.saveNav("guard", r, Set.of("guard.alert.view", "guard.admin.checks"));

            verify(apps).updateNavJson(eq("t_default"), eq("guard"), anyString());
        }

        @Test
        @DisplayName("★ 但本次上报里没有的码仍然拒收（不放松原校验）")
        void stillRejectsCodeOutsideReport() {
            var r = report(new NavItem("事件", "/app/incidents",
                    "guard.alert.view", null));

            assertThatThrownBy(() -> service.saveNav("guard", r, Set.of("guard.admin.checks")))
                    .isInstanceOf(IamAdminException.class)
                    .hasMessageContaining("guard.alert.view");
        }

        @Test
        @DisplayName("★ 权限码不存在 → 拒收，并说清后果")
        void rejectsUnknownPermission() {
            var r = report(new NavItem("模型", "/app/admin/models",
                    "ask.admin.nope", null));

            assertThatThrownBy(() -> service.saveNav("ask", r))
                    .isInstanceOf(IamAdminException.class)
                    .hasMessageContaining("ask.admin.nope")
                    .as("导航项指向不存在的码时它永远不显示，"
                            + "而管理员会以为'这个应用没有那个页面'");
        }

        @Test
        @DisplayName("★ path 必须以 / 开头")
        void rejectsRelativePath() {
            var r = report(new NavItem("模型", "admin/models", "ask.admin.models", null));

            assertThatThrownBy(() -> service.saveNav("ask", r))
                    .hasMessageContaining("必须以 / 开头");
        }

        @Test
        @DisplayName("★ permission 与 anyPermission 都空 → 拒收")
        void rejectsNoPermission() {
            var r = report(new NavItem("模型", "/app/admin/models", null, null));

            assertThatThrownBy(() -> service.saveNav("ask", r))
                    .hasMessageContaining("必须给 permission 或 anyPermission");
        }

        @Test
        @DisplayName("★ label 不能为空")
        void rejectsBlankLabel() {
            var r = report(new NavItem("  ", "/app/admin/models", "ask.admin.models", null));

            assertThatThrownBy(() -> service.saveNav("ask", r))
                    .hasMessageContaining("缺少 label");
        }

        @Test
        @DisplayName("合法上报 → 存进库")
        void savesValid() {
            var r = report(new NavItem("模型", "/app/admin/models",
                    "ask.admin.models", null));

            service.saveNav("ask", r);

            verify(apps).updateNavJson(eq("t_default"), eq("ask"), anyString());
        }

        @Test
        @DisplayName("校验不过时不写库")
        void doesNotSaveOnError() {
            assertThatThrownBy(() -> service.saveNav("ask",
                    report(new NavItem("模型", "/x", "ask.nope", null))))
                    .isInstanceOf(IamAdminException.class);

            verify(apps, never()).updateNavJson(anyString(), anyString(), anyString());
        }
    }
}
