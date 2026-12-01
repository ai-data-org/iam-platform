package com.liusongboyy.iam.app;

import com.liusongboyy.iam.config.IamProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 「能进入哪些应用」的判据。
 *
 * <p>它取代的是 IAM 顶栏那个写死的「去问数」——所以重点在于
 * <b>平台不该知道任何具体应用</b>：清单完全由 {@code iam_app} 驱动。
 */
class AppEntryServiceTest {

    private AppMapper apps;
    private AppEntryService service;

    @BeforeEach
    void setUp() {
        apps = mock(AppMapper.class);
        service = new AppEntryService(apps, new IamProperties());
    }

    private static AppRow app(String code, String name, String entryUrl, boolean enabled) {
        return new AppRow(1L, code, name, null, entryUrl, "WEB_APP", null,
                enabled, null, LocalDateTime.now(), null);
    }

    @Test
    @DisplayName("★ 清单完全来自库，平台代码里不写任何应用名")
    void entriesComeFromDatabase() {
        when(apps.selectAll(anyString())).thenReturn(List.of(
                app("alpha", "甲系统", "/app/alpha", true),
                app("beta", "乙系统", "/app/beta", true)));

        assertThat(service.entries())
                .extracting(AppEntryService.AppEntry::entryUrl)
                .containsExactly("/app/alpha", "/app/beta");
    }

    @Test
    @DisplayName("没填入口地址的不出现——服务间客户端不是给人点的")
    void appsWithoutEntryAreSkipped() {
        when(apps.selectAll(anyString())).thenReturn(List.of(
                app("svc", "服务", null, true),
                app("blank", "空白", "  ", true),
                app("ui", "界面", "/app/ui", true)));

        assertThat(service.entries())
                .extracting(AppEntryService.AppEntry::appCode)
                .containsExactly("ui");
    }

    @Test
    @DisplayName("停用的应用不出现")
    void disabledAppsAreSkipped() {
        when(apps.selectAll(anyString())).thenReturn(List.of(
                app("off", "停用", "/app/off", false)));

        assertThat(service.entries()).isEmpty();
    }

    @Test
    @DisplayName("★ 平台本体不列——用户已经在里面了")
    void iamItselfIsSkipped() {
        when(apps.selectAll(anyString())).thenReturn(List.of(
                app("iam", "账号中心", "/iam/app/admin/users", true),
                app("x", "某系统", "/app/x", true)));

        assertThat(service.entries())
                .extracting(AppEntryService.AppEntry::appCode)
                .containsExactly("x");
    }

    @Test
    @DisplayName("返回不可变副本，调用方改不动它")
    void returnsImmutableCopy() {
        when(apps.selectAll(anyString())).thenReturn(List.of(app("a", "A", "/app/a", true)));

        assertThat(service.entries()).isUnmodifiable();
    }
}
