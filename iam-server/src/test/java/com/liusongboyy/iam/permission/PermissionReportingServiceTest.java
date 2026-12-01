package com.liusongboyy.iam.permission;

import com.liusongboyy.iam.admin.IamAdminException;
import com.liusongboyy.iam.app.AppInputs;
import com.liusongboyy.iam.app.AppMapper;
import com.liusongboyy.iam.app.AppRow;
import com.liusongboyy.iam.config.IamProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 权限上报。
 *
 * <h2>它守的是三件事</h2>
 *
 * <ol>
 *   <li><b>前缀校验</b>——不校验的话库里会混进 {@code iam.users} 被
 *       {@code ask} 上报这种脏数据，而脏了之后"按应用查权限"全要改成模糊匹配</li>
 *   <li><b>新码进待审核</b>——上报是代码行为，一个 bug 可能上报一堆垃圾码</li>
 *   <li><b>「消失」的码什么都不做</b>——区分不了"真删了"和"上报有 bug"</li>
 * </ol>
 */
class PermissionReportingServiceTest {

    private PermissionMapper permissions;
    private PendingMapper pending;
    private AppMapper apps;
    private com.liusongboyy.iam.nav.AdminNavService nav;
    private PermissionReportingService service;

    private static final AppRow ASK_APP = new AppRow(
            2L, "ask", "问数", null, "/app/ask", "WEB_APP", "chatdata-web-bff",
            true, null, LocalDateTime.now(), null);

    @BeforeEach
    void setUp() {
        permissions = mock(PermissionMapper.class);
        pending = mock(PendingMapper.class);
        apps = mock(AppMapper.class);
        when(apps.selectAll(anyString())).thenReturn(List.of(ASK_APP));
        nav = mock(com.liusongboyy.iam.nav.AdminNavService.class);
        service = new PermissionReportingService(permissions, pending, apps, nav, new IamProperties());
    }

    private static AppInputs.PermissionItem item(String code, String kind) {
        return new AppInputs.PermissionItem(code, "标签-" + code, kind, null, false);
    }

    @Nested
    @DisplayName("校验")
    class Validation {

        @Test
        @DisplayName("★ 前缀不对 → 拒收，并说明规则")
        void rejectsWrongPrefix() {
            // ask 应用上报了一个 iam.* 的码
            assertThatThrownBy(() -> service.report("ask", new AppInputs.PermissionReport(
                    "1.0", List.of(item("iam.users", "PAGE")), null)))
                    .isInstanceOf(IamAdminException.class)
                    .hasMessageContaining("必须以「ask.」开头");

            verify(pending, never()).insertPending(any(), any(), any(), any(), any(), any(), anyBoolean());
        }

        @Test
        @DisplayName("★ 一条不合法 → 整批拒绝（不做部分成功）")
        void rejectsWholeBatchOnOneBadItem() {
            assertThatThrownBy(() -> service.report("ask", new AppInputs.PermissionReport(
                    "1.0", List.of(
                            item("ask.admin.models", "PAGE"),
                            item("iam.users", "PAGE")), null)))   // 这条不合法
                    .isInstanceOf(IamAdminException.class);

            // 合法的那条也不该进去——部分成功会让库处于"一半新一半旧"的状态
            verify(pending, never()).insertPending(any(), any(), any(), any(), any(), any(), anyBoolean());
        }

        @Test
        @DisplayName("★ 重复的码 → 拒绝")
        void rejectsDuplicateCodes() {
            assertThatThrownBy(() -> service.report("ask", new AppInputs.PermissionReport(
                    "1.0", List.of(
                            item("ask.admin.models", "PAGE"),
                            item("ask.admin.models", "PAGE")), null)))
                    .hasMessageContaining("重复");
        }

        @Test
        @DisplayName("★ kind 不合法 → 拒绝并列出可选项")
        void rejectsBadKind() {
            assertThatThrownBy(() -> service.report("ask", new AppInputs.PermissionReport(
                    "1.0", List.of(item("ask.admin.models", "WRONG")), null)))
                    .hasMessageContaining("不支持的 kind")
                    .hasMessageContaining("MODULE");
        }

        @Test
        @DisplayName("★ parent 不在清单里也不在库里 → 拒绝")
        void rejectsUnknownParent() {
            when(permissions.selectActiveCodesByApp(anyString(), eq("ask")))
                    .thenReturn(List.of());

            assertThatThrownBy(() -> service.report("ask", new AppInputs.PermissionReport(
                    "1.0", List.of(new AppInputs.PermissionItem(
                            "ask.admin.models", "模型", "PAGE", "ask.admin", false)), null)))
                    .hasMessageContaining("不在本次上报里");
        }

        @Test
        @DisplayName("parent 在本次清单里 → 通过")
        void acceptsParentInSameReport() {
            when(permissions.selectActiveCodesByApp(anyString(), anyString())).thenReturn(List.of());
            when(permissions.selectByCode(anyString(), anyString())).thenReturn(null);

            var r = service.report("ask", new AppInputs.PermissionReport("1.0", List.of(
                    item("ask.admin", "MODULE"),
                    new AppInputs.PermissionItem("ask.admin.models", "模型", "PAGE", "ask.admin", false)), null));

            assertThat(r.pendingAdded()).isEqualTo(2);
        }
    }

    @Nested
    @DisplayName("变更处理")
    class Changes {

        @Test
        @DisplayName("★ 新码 → 进待审核，不直接进主表")
        void newCodeGoesToPending() {
            when(permissions.selectActiveCodesByApp(anyString(), anyString())).thenReturn(List.of());
            when(permissions.selectByCode(anyString(), anyString())).thenReturn(null);

            var r = service.report("ask", new AppInputs.PermissionReport(
                    "1.0", List.of(item("ask.admin.models", "PAGE")), null));

            assertThat(r.pendingAdded()).isEqualTo(1);
            verify(pending).insertPending(eq("t_default"), eq("ask"),
                    eq("ask.admin.models"), any(), eq("PAGE"), any(), eq(false));
            // **不直接进主表**：那等于让应用的单次上报直接改变"哪些权限可以授予角色"
            verify(permissions, never()).insert(any());
        }

        @Test
        @DisplayName("★ 已存在的码标签变了 → 直接更新，不审核")
        void existingCodeLabelChangeUpdatesDirectly() {
            // 库里已有父节点，本次上报不必重复带
            when(permissions.selectActiveCodesByApp(anyString(), anyString()))
                    .thenReturn(List.of("ask.admin", "ask.admin.models"));
            when(permissions.selectByCode(anyString(), eq("ask.admin.models")))
                    .thenReturn(new PermissionRow(1, "ask", "ask.admin.models", "旧标签",
                            "PAGE", "ask.admin", false, 1, null));

            var r = service.report("ask", new AppInputs.PermissionReport(
                    "1.0", List.of(new AppInputs.PermissionItem(
                            "ask.admin.models", "新标签", "PAGE", "ask.admin", false)), null));

            assertThat(r.updated()).isEqualTo(1);
            verify(permissions).updateMeta(anyString(), eq("ask.admin.models"),
                    eq("新标签"), eq("PAGE"), eq("ask.admin"), eq(false));
            verify(pending, never()).insertPending(any(), any(), any(), any(), any(), any(), anyBoolean());
        }

        @Test
        @DisplayName("★ 上报的清单少了一个码 → 什么都不做")
        void missingCodeDoesNothing() {
            // 库里有两个码，这次只上报一个
            when(permissions.selectActiveCodesByApp(anyString(), anyString()))
                    .thenReturn(List.of("ask.admin.models", "ask.admin.old"));
            when(permissions.selectByCode(anyString(), eq("ask.admin.models")))
                    .thenReturn(new PermissionRow(1, "ask", "ask.admin.models", "标签-ask.admin.models",
                            "PAGE", null, false, 1, null));

            service.report("ask", new AppInputs.PermissionReport(
                    "1.0", List.of(item("ask.admin.models", "PAGE")), null));

            // **不 retire、不删除。** 区分不了"真删了"和"上报有 bug / 降级"，
            // 所以交给管理员手动确认
            verify(permissions, never()).retire(anyString(), anyString());
        }

        @Test
        @DisplayName("★ 空清单 → 不做任何变更（也不报错）")
        void emptyReportDoesNothing() {
            var r = service.report("ask", new AppInputs.PermissionReport("1.0", List.of(), null));

            assertThat(r.pendingAdded()).isZero();
            verify(pending, never()).insertPending(any(), any(), any(), any(), any(), any(), anyBoolean());
            verify(permissions, never()).retire(anyString(), anyString());
        }

        @Test
        @DisplayName("应用不存在 → 拒绝")
        void unknownAppRejected() {
            assertThatThrownBy(() -> service.report("nope", new AppInputs.PermissionReport(
                    "1.0", List.of(item("nope.x", "PAGE")), null)))
                    .hasMessageContaining("应用不存在");
        }
    }
}
