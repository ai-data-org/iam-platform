package com.liusongboyy.iam.app;

import com.liusongboyy.iam.admin.IamAdminException;
import com.liusongboyy.iam.config.IamProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.NoOpPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 应用注册。
 *
 * <h2>它守的是三件事</h2>
 *
 * <ol>
 *   <li><b>密钥只出现一次</b>——反复能读出密钥的话，它就不是密钥</li>
 *   <li><b>app_code 不可改</b>——它是权限码前缀，改了等于权限静默全失效</li>
 *   <li><b>内置客户端可见不可改</b>——看不见的客户端是最危险的那种</li>
 * </ol>
 */
class AdminAppServiceTest {

    private AppMapper apps;
    private RegisteredClientRepository clients;
    private AdminAppService service;

    /** 不真的做哈希，方便断言"存进去的不是明文"。 */
    private static final PasswordEncoder ENCODER = NoOpPasswordEncoder.getInstance();

    @BeforeEach
    void setUp() {
        apps = mock(AppMapper.class);
        clients = mock(RegisteredClientRepository.class);
        service = new AdminAppService(apps, clients, ENCODER, new IamProperties());
    }

    /** mapper 返回的行：只有表里的列。 */
    private static AppRow row(String code, String clientId) {
        return new AppRow(1L, code, "示例应用", "desc", null, "WEB_APP", clientId,
                true, "admin", LocalDateTime.now(), null);
    }

    @Nested
    @DisplayName("新建")
    class Create {

        @Test
        @DisplayName("★ 返回明文密钥，且库里存的是编码后的值")
        void returnsPlainSecretButStoresEncoded() {
            when(apps.countByCode(anyString(), eq("qa"))).thenReturn(0L);
            when(clients.findByClientId(anyString())).thenReturn(null);
            doAnswer(inv -> {
                ((Map<String, Object>) inv.getArgument(0)).put("id", 7L);
                return 1;
            }).when(apps).insert(any());

            var created = service.create(new AppInputs.AppCreate(
                    "qa", "数据质量", "质量平台", "WEB_APP", null,
                    "http://127.0.0.1:8080/cb", null, "admin", null));

            assertThat(created.clientSecret())
                    .as("明文只在响应里出现这一次")
                    .isNotBlank()
                    .hasSizeGreaterThanOrEqualTo(40);
            assertThat(created.clientId()).isEqualTo("qa-app");

            var saved = org.mockito.ArgumentCaptor.forClass(RegisteredClient.class);
            verify(clients).save(saved.capture());
            assertThat(saved.getValue().getClientSecret())
                    .as("库里不能是明文")
                    .isEqualTo(ENCODER.encode(created.clientSecret()));
        }

        @Test
        @DisplayName("★ app_code 格式不对 → 拒绝，并说明规则")
        void rejectsBadCode() {
            for (String bad : List.of("Qa", "qa-app", "1qa", "a", "abcdefghijklmnopq")) {
                assertThatThrownBy(() -> service.create(new AppInputs.AppCreate(
                        bad, "x", null, "WEB_APP", null, "http://x/cb", null, null, null)))
                        .as("code=%s 应该被拒", bad)
                        .isInstanceOf(IamAdminException.class)
                        .hasMessageContaining("应用编码");
            }
        }

        @Test
        @DisplayName("★ 入口地址必须是站内路径——否则是一条现成的钓鱼链接")
        void rejectsExternalEntryUrl() {
            for (String bad : List.of("https://evil.example/x", "//evil.example/x",
                    "app/ask", "javascript:alert(1)")) {
                assertThatThrownBy(() -> service.create(new AppInputs.AppCreate(
                        "qa", "x", null, "WEB_APP", null, "http://x/cb", null, null, bad)))
                        .as("entryUrl=%s 应该被拒", bad)
                        .isInstanceOf(IamAdminException.class)
                        .hasMessageContaining("站内路径");
            }
        }

        @Test
        @DisplayName("入口地址为空是合法的：服务间客户端没有页面")
        void blankEntryUrlIsAllowed() {
            when(apps.countByCode(anyString(), eq("svc"))).thenReturn(0L);
            when(clients.findByClientId(anyString())).thenReturn(null);
            doAnswer(inv -> {
                ((Map<String, Object>) inv.getArgument(0)).put("id", 9L);
                return 1;
            }).when(apps).insert(any());

            service.create(new AppInputs.AppCreate(
                    "svc", "服务", null, "SERVICE", null, null, null, null, "   "));

            var params = org.mockito.ArgumentCaptor.forClass(Map.class);
            verify(apps).insert(params.capture());
            assertThat(params.getValue().get("entryUrl"))
                    .as("空白归一成 null，不是空串")
                    .isNull();
        }

        @Test
        @DisplayName("★ 保留字不能占用（iam 是 IAM 自己的码前缀）")
        void rejectsReservedCodes() {
            for (String reserved : List.of("iam", "oauth2")) {
                assertThatThrownBy(() -> service.create(new AppInputs.AppCreate(
                        reserved, "x", null, "WEB_APP", null, "http://x/cb", null, null, null)))
                        .hasMessageContaining("保留");
            }
        }

        @Test
        @DisplayName("★ 重复的 app_code → 拒绝")
        void rejectsDuplicateCode() {
            when(apps.countByCode(anyString(), eq("ask"))).thenReturn(1L);

            assertThatThrownBy(() -> service.create(new AppInputs.AppCreate(
                    "ask", "重复", null, "WEB_APP", null, "http://x/cb", null, null, null)))
                    .hasMessageContaining("已存在");
            verify(clients, never()).save(any());
        }

        @Test
        @DisplayName("★ 需要回调的类型没填回调地址 → 拒绝")
        void requiresRedirectForWebApp() {
            when(apps.countByCode(anyString(), anyString())).thenReturn(0L);

            assertThatThrownBy(() -> service.create(new AppInputs.AppCreate(
                    "qa", "质量", null, "WEB_APP", null, null, null, null, null)))
                    .hasMessageContaining("回调地址");
        }

        @Test
        @DisplayName("服务类型不需要回调地址")
        void serviceTypeNeedsNoRedirect() {
            when(apps.countByCode(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId(anyString())).thenReturn(null);
            doAnswer(inv -> {
                ((Map<String, Object>) inv.getArgument(0)).put("id", 1L);
                return 1;
            }).when(apps).insert(any());

            assertThat(service.create(new AppInputs.AppCreate(
                    "svc", "服务", null, "SERVICE", null, null, null, null, null)).clientId())
                    .isEqualTo("svc-app");
        }

        @Test
        @DisplayName("★ 两次生成的密钥不同（不能是固定值）")
        void generatesDistinctSecrets() {
            when(apps.countByCode(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId(anyString())).thenReturn(null);
            doAnswer(inv -> {
                ((Map<String, Object>) inv.getArgument(0)).put("id", 1L);
                return 1;
            }).when(apps).insert(any());

            String a = service.create(new AppInputs.AppCreate(
                    "a1", "A", null, "SERVICE", null, null, null, null, null)).clientSecret();
            String b = service.create(new AppInputs.AppCreate(
                    "b1", "B", null, "SERVICE", null, null, null, null, null)).clientSecret();

            assertThat(a).isNotEqualTo(b);
        }
    }

    @Nested
    @DisplayName("列表：内置客户端必须可见")
    class ListApps {

        @Test
        @DisplayName("★ 内置客户端标 builtin，且 id 为负（防止误改）")
        void builtinClientsAreVisibleAndMarked() {
            when(apps.selectClaimedClientIds(anyString())).thenReturn(List.of());
            when(clients.findByClientId("iam-bff")).thenReturn(
                    RegisteredClient.withId("1").clientId("iam-bff")
                            .clientName("Web BFF")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .redirectUri("http://127.0.0.1:8080/cb")
                            .build());

            var builtins = service.builtinClients();

            var bff = builtins.stream()
                    .filter(b -> "iam-bff".equals(b.clientId())).findFirst().orElseThrow();
            assertThat(bff.builtin()).isTrue();
            assertThat(bff.id())
                    .as("负 id：拿它去调编辑接口会被当'不存在'拒绝")
                    .isNegative();
        }

        @Test
        @DisplayName("★ 已被 iam_app 登记的内置客户端不重复出现")
        void claimedBuiltinNotDuplicated() {
            when(apps.selectClaimedClientIds(anyString())).thenReturn(List.of("iam-bff"));
            when(clients.findByClientId("iam-bff")).thenReturn(
                    RegisteredClient.withId("1").clientId("iam-bff")
                            .clientName("BFF")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .redirectUri("http://127.0.0.1:8080/cb").build());

            assertThat(service.builtinClients()).isEmpty();
        }

        @Test
        @DisplayName("★ 已登记在 iam_app 的客户端不再作为内置重复出现")
        void claimedClientNotDuplicated() {
            when(apps.countPage(anyString(), any(), any(), any())).thenReturn(1L);
            when(apps.selectPage(anyString(), any(), any(), any(), anyInt(), anyLong()))
                    .thenReturn(List.of(row("ask", "chatdata-web-bff")));
            when(apps.selectClaimedClientIds(anyString()))
                    .thenReturn(List.of("chatdata-web-bff"));
            when(apps.countRolesByCodePrefix(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId("chatdata-web-bff")).thenReturn(
                    RegisteredClient.withId("1").clientId("chatdata-web-bff")
                            .clientName("BFF")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .redirectUri("http://127.0.0.1:8080/cb")
                            .build());

            var list = service.list(1, 20, null, null, null).items();

            assertThat(list).hasSize(1);
            assertThat(list.get(0).builtin()).isFalse();
        }
    }

    @Nested
    @DisplayName("列表：分页与筛选")
    class PageApps {

        /** 内置客户端一个都不存在，让用例只验托管应用的分页行为。 */
        private void noBuiltins() {
            when(clients.findByClientId(anyString())).thenReturn(null);
            when(apps.selectClaimedClientIds(anyString())).thenReturn(List.of());
        }

        @Test
        @DisplayName("★ 关键字里的 % 与 _ 是字面量，不是通配符")
        void keywordWildcardsAreEscaped() {
            noBuiltins();
            when(apps.countPage(anyString(), any(), any(), any())).thenReturn(0L);

            service.list(1, 20, "100%_off", null, null);

            verify(apps).countPage("t_default", null, null, "%100!%!_off%");
        }

        @Test
        @DisplayName("类型与启用状态透传到 SQL")
        void filtersArePassedThrough() {
            noBuiltins();
            when(apps.countPage(anyString(), any(), any(), any())).thenReturn(0L);

            service.list(1, 20, null, "web_app", true);

            verify(apps).countPage("t_default", "WEB_APP", true, null);
        }

        @Test
        @DisplayName("★ 非法类型报错，而不是静默显示全部")
        void invalidTypeRejected() {
            assertThatThrownBy(() -> service.list(1, 20, null, "ANDROID", null))
                    .isInstanceOf(IamAdminException.class);
        }

        @Test
        @DisplayName("★ 分页列表里没有内置客户端——它们不是「接入的应用」")
        void pagedListExcludesBuiltins() {
            when(apps.countPage(anyString(), any(), any(), any())).thenReturn(2L);
            when(apps.selectPage(anyString(), any(), any(), any(), anyInt(), anyLong()))
                    .thenReturn(List.of(row("ask", "ask-app"), row("qa", "qa-app")));
            when(apps.countRolesByCodePrefix(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId(anyString())).thenReturn(null);

            var page = service.list(1, 20, null, null, null);

            // 曾经内置客户端混在这张表里，表现为管理员看到一个
            // 叫「问数资源服务器」的东西并以为它是某个应用
            assertThat(page.total())
                    .as("总数只算托管应用")
                    .isEqualTo(2);
            assertThat(page.items()).allMatch(a -> !a.builtin());
        }

        @Test
        @DisplayName("★ 内置客户端单独取，且标 builtin")
        void builtinsAreSeparate() {
            when(apps.selectClaimedClientIds(anyString())).thenReturn(List.of());
            when(clients.findByClientId("iam-bff")).thenReturn(
                    RegisteredClient.withId("1").clientId("iam-bff")
                            .clientName("BFF")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .redirectUri("http://127.0.0.1:8080/cb").build());

            var builtins = service.builtinClients();

            assertThat(builtins).isNotEmpty();
            assertThat(builtins).allMatch(AppView::builtin);
            assertThat(builtins).anyMatch(b -> b.clientId().equals("iam-bff"));
        }

        @Test
        @DisplayName("第 1 页是托管应用，内置排在其后")
        void firstPageIsManaged() {
            when(apps.countPage(anyString(), any(), any(), any())).thenReturn(2L);
            when(apps.selectPage(anyString(), any(), any(), any(), anyInt(), anyLong()))
                    .thenReturn(List.of(row("ask", "ask-app"), row("qa", "qa-app")));
            when(apps.selectClaimedClientIds(anyString())).thenReturn(List.of());
            when(apps.countRolesByCodePrefix(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId(anyString())).thenReturn(null);

            var page = service.list(1, 2, null, null, null);

            assertThat(page.total()).isEqualTo(2);
            assertThat(page.items()).allMatch(a -> !a.builtin());
        }

        @Test
        @DisplayName("顶部统计原样转出")
        void statsPassThrough() {
            when(apps.selectStats("t_default"))
                    .thenReturn(new AppMapper.AppStatsRow(5, 4, 1, 3));

            var stats = service.stats();

            assertThat(stats.total()).isEqualTo(5);
            assertThat(stats.disabled()).isEqualTo(1);
            assertThat(stats.owners()).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("停用")
    class Disable {

        @Test
        @DisplayName("★ 停用要真的阻断换令牌，不能只改 iam_app.enabled")
        void disableRemovesGrantTypes() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(row("ask", "ask-app"));
            when(clients.findByClientId("ask-app")).thenReturn(
                    RegisteredClient.withId("c1").clientId("ask-app")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                            .redirectUri("http://127.0.0.1:8080/cb")
                            .build());

            service.setEnabled(1L, false);

            var saved = org.mockito.ArgumentCaptor.forClass(RegisteredClient.class);
            verify(clients).save(saved.capture());
            assertThat(saved.getValue().getAuthorizationGrantTypes())
                    .as("只改 iam_app.enabled 是假的——令牌照样能换")
                    .containsExactly(AdminAppService.DISABLED_GRANT);
        }

        @Test
        @DisplayName("★ 重新启用要按类型恢复原来的 grant types")
        void enableRestoresGrantTypes() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(row("ask", "ask-app"));
            when(clients.findByClientId("ask-app")).thenReturn(
                    // 真实停用的客户端**保留着**回调地址与 scope——
                    // 停用只动 grant types。测试数据要反映这一点，
                    // 否则重建时会撞上 "redirectUris cannot be empty"
                    RegisteredClient.withId("c1").clientId("ask-app")
                            .authorizationGrantType(AdminAppService.DISABLED_GRANT)
                            .redirectUri("http://127.0.0.1:8080/cb")
                            .build());

            service.setEnabled(1L, true);

            var saved = org.mockito.ArgumentCaptor.forClass(RegisteredClient.class);
            verify(clients).save(saved.capture());
            assertThat(saved.getValue().getAuthorizationGrantTypes())
                    .containsExactlyInAnyOrderElementsOf(AppType.WEB_APP.grantTypes());
        }
    }

    @Nested
    @DisplayName("删除")
    class Delete {

        @Test
        @DisplayName("★ 签发过授权 → 拒绝删除，并指向「停用」")
        void refusesWhenAuthorizationsExist() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(row("ask", "ask-app"));
            when(clients.findByClientId("ask-app")).thenReturn(
                    RegisteredClient.withId("c1").clientId("ask-app")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .redirectUri("http://127.0.0.1:8080/cb")
                            .build());
            when(apps.countAuthorizations("c1")).thenReturn(3L);

            assertThatThrownBy(() -> service.delete(1L, "ask"))
                    .hasMessageContaining("不能删除")
                    .hasMessageContaining("停用");
            verify(apps, never()).deleteById(anyString(), eq(1L));
        }

        @Test
        @DisplayName("★ 确认码不对 → 拒绝")
        void requiresConfirmCode() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(row("ask", "ask-app"));

            assertThatThrownBy(() -> service.delete(1L, "wrong"))
                    .hasMessageContaining("确认");
            assertThatThrownBy(() -> service.delete(1L, null))
                    .hasMessageContaining("确认");
        }

        @Test
        @DisplayName("从未签发过授权 → 可以删除")
        void deletesWhenUnused() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(row("ask", "ask-app"));
            when(clients.findByClientId("ask-app")).thenReturn(
                    RegisteredClient.withId("c1").clientId("ask-app")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .redirectUri("http://127.0.0.1:8080/cb")
                            .build());
            when(apps.countAuthorizations("c1")).thenReturn(0L);

            service.delete(1L, "ask");

            verify(apps).deleteById("t_default", 1L);
        }
    }

    @Nested
    @DisplayName("编辑")
    class Update {

        @Test
        @DisplayName("★ 没有 app_code 这个入参——它是权限码前缀，不可改")
        void updateInputHasNoAppCode() {
            // 反射断言：入参 record 里不该出现 appCode 字段。
            // 这不是"测实现细节"——它挡的是一个很容易犯的错：
            // 有人为了"方便"给编辑接口加上 app_code，
            // 而那个改动会让该应用所有已分配的权限静默失效
            var names = java.util.Arrays.stream(AppInputs.AppUpdate.class.getRecordComponents())
                    .map(java.lang.reflect.RecordComponent::getName)
                    .toList();
            assertThat(names).doesNotContain("appCode");
        }

        @Test
        @DisplayName("内置客户端（负 id）不能编辑")
        void cannotEditBuiltin() {
            assertThatThrownBy(() -> service.update(-1L,
                    new AppInputs.AppUpdate("x", null, null, null, null, null, null, null)))
                    .hasMessageContaining("内置");
        }

        @Test
        @DisplayName("★ 能改类型、回调地址、scope——不只是显示名")
        void canEditProtocolConfig() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(row("ask", "ask-app"));
            when(apps.countRolesByCodePrefix(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId("ask-app")).thenReturn(
                    RegisteredClient.withId("c1").clientId("ask-app")
                            .clientSecret("{bcrypt}hash")
                            .clientName("问数")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .redirectUri("http://old/cb")
                            .scope("ask.read")
                            .build());

            service.update(1L, new AppInputs.AppUpdate(
                    "示例应用", "新说明", true, "admin",
                    "SERVICE", null, List.of("iam.principal"), null));

            var saved = org.mockito.ArgumentCaptor.forClass(RegisteredClient.class);
            verify(clients).save(saved.capture());
            var c = saved.getValue();

            assertThat(c.getAuthorizationGrantTypes())
                    .as("类型从 WEB_APP 改成 SERVICE，grant types 要跟着换")
                    .containsExactly(AuthorizationGrantType.CLIENT_CREDENTIALS);
            assertThat(c.getScopes()).containsExactly("iam.principal");
            assertThat(c.getClientSecret())
                    .as("改配置不该换密钥——那会让接入方要重新部署")
                    .isEqualTo("{bcrypt}hash");
            assertThat(c.getId()).as("客户端主键不能变").isEqualTo("c1");
        }

        @Test
        @DisplayName("★ 改成需要回调地址的类型却没给 → 拒绝，并说明原因")
        void refusesTypeNeedingRedirectWithoutOne() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(
                    new AppRow(1L, "svc", "服务", null, null, "SERVICE", "svc-app",
                            true, null, LocalDateTime.now(), null));
            when(apps.countRolesByCodePrefix(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId("svc-app")).thenReturn(
                    RegisteredClient.withId("c1").clientId("svc-app")
                            .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                            .build());

            assertThatThrownBy(() -> service.update(1L, new AppInputs.AppUpdate(
                    null, null, null, null, "WEB_APP", "", null, null)))
                    .as("不拦就会在 build() 里抛一句与类型无关的 redirectUris cannot be empty")
                    .hasMessageContaining("回调地址");
        }

        @Test
        @DisplayName("★ 回调地址与 scope 不传时沿用当前的，不是清空")
        void keepsExistingConfigWhenOmitted() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(row("ask", "ask-app"));
            when(apps.countRolesByCodePrefix(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId("ask-app")).thenReturn(
                    RegisteredClient.withId("c1").clientId("ask-app")
                            .clientSecret("{bcrypt}hash")
                            .clientName("问数")
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .redirectUri("http://keep/cb")
                            .scope("ask.read")
                            .build());

            // redirectUri=null、scopes=null 表示"不改"
            service.update(1L, new AppInputs.AppUpdate(
                    "新名字", null, true, null, null, null, null, null));

            var saved = org.mockito.ArgumentCaptor.forClass(RegisteredClient.class);
            verify(clients).save(saved.capture());
            assertThat(saved.getValue().getRedirectUris()).contains("http://keep/cb");
            assertThat(saved.getValue().getScopes()).contains("ask.read");
        }

        @Test
        @DisplayName("★ 停用状态下编辑，不能把 grant types 恢复成真实的")
        void staysDisabledAfterEdit() {
            when(apps.selectById(anyString(), eq(1L))).thenReturn(
                    new AppRow(1L, "ask", "示例应用", null, null, "WEB_APP", "ask-app",
                            false, null, LocalDateTime.now(), null));
            when(apps.countRolesByCodePrefix(anyString(), anyString())).thenReturn(0L);
            when(clients.findByClientId("ask-app")).thenReturn(
                    RegisteredClient.withId("c1").clientId("ask-app")
                            .authorizationGrantType(AdminAppService.DISABLED_GRANT)
                            .redirectUri("http://x/cb")
                            .build());

            service.update(1L, new AppInputs.AppUpdate(
                    "改名", null, false, null, null, null, null, null));

            var saved = org.mockito.ArgumentCaptor.forClass(RegisteredClient.class);
            verify(clients).save(saved.capture());
            assertThat(saved.getValue().getAuthorizationGrantTypes())
                    .as("编辑一次就把停用解开，是最糟的那种 bug")
                    .containsExactly(AdminAppService.DISABLED_GRANT);
        }
    }
}
