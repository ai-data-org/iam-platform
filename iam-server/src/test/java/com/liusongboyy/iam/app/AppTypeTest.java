package com.liusongboyy.iam.app;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 应用类型 → 客户端配置的翻译。
 *
 * <h2>为什么要有「与真实常量一致」这条测试</h2>
 *
 * <p>{@link AppType} 里的自定义 grant 字符串是**字面量重复**：
 * 真实常量在 {@code channel} / {@code embed} / {@code agentproxy} 包里，
 * 而本类在 {@code app} 包——引用它们会形成循环依赖
 * （那些 Provider 需要本类的类型来判断边界）。
 *
 * <p>重复的代价是可能漂移：有人改了 {@code ChannelGrantType.CHANNEL} 的值，
 * 而这里没跟着改，表现是「建了渠道应用但换不到令牌」——
 * 报错是 {@code unsupported_grant_type}，与"字符串写错了"看起来毫无关系。
 *
 * <p>所以下面用反射读真实常量来比对。反射失败时**测试失败**而不是跳过：
 * 跳过等于这条防线不存在。
 */
class AppTypeTest {

    @Test
    @DisplayName("★ 自定义 grant 字符串与真实常量一致")
    void grantStringsMatchRealConstants() throws Exception {
        assertThat(constantOf("com.liusongboyy.iam.channel.ChannelGrantType", "CHANNEL"))
                .as("渠道 grant")
                .isEqualTo(AppType.CHANNEL.grantTypes().get(0).getValue());

        // EmbedGrantType 的常量是 String VALUE，不是 AuthorizationGrantType
        assertThat(constantOfString("com.liusongboyy.iam.embed.EmbedGrantType", "VALUE"))
                .as("嵌入 grant")
                .isEqualTo(AppType.EMBED_HOST.grantTypes().get(0).getValue());

        assertThat(constantOf("com.liusongboyy.iam.agentproxy.AgentProxyGrantType", "AGENT_PROXY"))
                .as("A2A 代理 grant")
                .isEqualTo(AppType.AGENT.grantTypes().get(0).getValue());
    }

    /** 读某个类里的 {@code AuthorizationGrantType} 常量。 */
    private static String constantOf(String className, String fieldName) throws Exception {
        Class<?> cls = Class.forName(className);
        Object value = cls.getField(fieldName).get(null);
        return (String) value.getClass().getMethod("getValue").invoke(value);
    }

    /** 读某个类里的 {@code String} 常量。 */
    private static String constantOfString(String className, String fieldName) throws Exception {
        return (String) Class.forName(className).getField(fieldName).get(null);
    }

    @Test
    @DisplayName("解析大小写不敏感，非法值给出可选项")
    void parseIsForgivingButExplains() {
        assertThat(AppType.parse("web_app")).isEqualTo(AppType.WEB_APP);
        assertThat(AppType.parse(" SERVICE ")).isEqualTo(AppType.SERVICE);

        assertThatThrownBy(() -> AppType.parse("nope"))
                .hasMessageContaining("不支持")
                .hasMessageContaining("WEB_APP");
        assertThatThrownBy(() -> AppType.parse(""))
                .hasMessageContaining("不能为空");
    }

    @Test
    @DisplayName("★ token TTL 按类型分：交互式的长，一次性的短")
    void ttlByType() {
        // 这个区分是从现有 5 个客户端的实际配置里总结出来的
        assertThat(AppType.WEB_APP.tokenTtl().toMinutes()).isEqualTo(30);
        assertThat(AppType.SERVICE.tokenTtl().toMinutes()).isEqualTo(30);
        assertThat(AppType.CHANNEL.tokenTtl().toMinutes()).isEqualTo(5);
        assertThat(AppType.EMBED_HOST.tokenTtl().toMinutes()).isEqualTo(5);
        assertThat(AppType.AGENT.tokenTtl().toMinutes()).isEqualTo(5);
    }

    @Test
    @DisplayName("★ 只有需要回调的类型才要求填回调地址")
    void redirectUriOnlyForBrowserTypes() {
        assertThat(AppType.WEB_APP.needsRedirectUri()).isTrue();
        assertThat(AppType.EMBED_HOST.needsRedirectUri())
                .as("嵌入走自定义 grant，不经过授权码流程，不需要回调地址")
                .isFalse();
        assertThat(AppType.SERVICE.needsRedirectUri()).isFalse();
        assertThat(AppType.CHANNEL.needsRedirectUri()).isFalse();
        assertThat(AppType.AGENT.needsRedirectUri()).isFalse();
    }

    @Test
    @DisplayName("★ 反推类型：从已注册的客户端认出它是什么")
    void infersTypeFromClient() {
        for (AppType type : List.of(AppType.WEB_APP, AppType.SERVICE,
                AppType.CHANNEL, AppType.EMBED_HOST, AppType.AGENT)) {
            var client = type.toClient("c-" + type, "secret", type.name(),
                    null, type.needsRedirectUri() ? "http://127.0.0.1:8080/cb" : null).build();

            assertThat(AppType.infer(client))
                    .as("%s 应该能被反推出来", type)
                    .contains(type);
        }
    }

    @Test
    @DisplayName("★ 不填 scope 时不给任何业务 scope（IAM 不知道接入方的业务）")
    void defaultScopesAreEmpty() {
        // 曾经默认给 ask.read / ask.feedback —— 拆分期遗留。它让每个新接入的应用
        // 凭空拿到问数的 scope，而 scope 是资源服务器判能力的依据
        for (AppType type : AppType.values()) {
            assertThat(type.effectiveScopes(null))
                    .as("%s 不该有默认业务 scope", type)
                    .isEmpty();
            assertThat(type.effectiveScopes(List.of())).isEmpty();
        }
        // 填了就用填的
        assertThat(AppType.SERVICE.effectiveScopes(List.of("custom.scope")))
                .containsExactly("custom.scope");
    }
}
