package com.liusongboyy.iam.app;

import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 应用类型：**意图**，而不是协议细节。
 *
 * <h2>为什么不让管理员直接选 grant type</h2>
 *
 * <p>{@code urn:chatdata:params:oauth:grant-type:embed} 这种串没人记得住，
 * 而它背后的语义是「我要把一个页面嵌进宿主系统」。用类型表达意图，
 * 由本类翻译成正确的客户端配置——选错了不会报错、只是换不到令牌，
 * 那种失败最难查。
 *
 * <h2>每种类型带什么</h2>
 *
 * <p>不只决定 grant type，还决定 token 有效期：
 *
 * <ul>
 *   <li>{@code WEB_APP} / {@code SERVICE}：30 分钟。它们会反复用，长一点少换几次</li>
 *   <li>其余三种：5 分钟。它们拿到就立刻用，短 TTL 削弱泄露影响面</li>
 * </ul>
 *
 * <p>这个区分是从现有 5 个客户端的实际配置里总结出来的，不是拍脑袋定的。
 */
public enum AppType {

    /**
     * 浏览器应用，走 BFF 模式。
     *
     * <p>浏览器只拿会话 Cookie，令牌留在网关（BFF 模式）。
     * 所以 {@code requireProofKey} 必须开（OAuth 2.1 强制 PKCE）。
     */
    WEB_APP("Web 应用（浏览器）", true),

    /**
     * 服务间调用。
     *
     * <p>没有回调地址、没有 refresh token——它本来就是长期在线的服务，
     * 令牌过期了自己再换一张。
     */
    SERVICE("服务间调用", false),

    /**
     * IM 渠道（飞书/钉钉/企微机器人）。
     *
     * <p>它换的是「代表某个已绑定用户」的令牌，边界在
     * {@code ChannelGrantAuthenticationProvider} 里，不在这里。
     */
    CHANNEL("IM 渠道", false),

    /**
     * 嵌入式宿主：宿主页面里用 iframe 嵌问数。
     *
     * <p><b>不需要回调地址</b>：它走自定义 embed grant（宿主后端直接换令牌），
     * 不经过授权码流程。给它要求 redirect_uri 会让管理员填一个用不到的字段，
     * 而"填了没用"比"没填"更让人困惑。
     */
    EMBED_HOST("嵌入式宿主", false),

    /** A2A agent：代表被代理的用户去调用接入方。 */
    AGENT("A2A Agent", false);

    private final String label;
    private final boolean needsRedirectUri;

    AppType(String label, boolean needsRedirectUri) {
        this.label = label;
        this.needsRedirectUri = needsRedirectUri;
    }

    public String label() {
        return label;
    }

    /** 是否需要填回调地址。表单据此显示/隐藏那一栏。 */
    public boolean needsRedirectUri() {
        return needsRedirectUri;
    }

    /**
     * 解析字符串，不合法时给一句**能指导行动**的话。
     *
     * <p>不返回 {@code Optional} 让调用方自己拼消息：那样每个调用点都会
     * 写一遍「不认识的应用类型」，措辞迟早不一致。
     */
    public static AppType parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("应用类型不能为空");
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "不支持的应用类型：" + raw + "（可选：" + names() + "）");
        }
    }

    public static String names() {
        StringBuilder sb = new StringBuilder();
        for (AppType t : values()) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(t.name());
        }
        return sb.toString();
    }

    /**
     * 展开成 OAuth 客户端配置。
     *
     * @param scopes 该应用能申请的 scope。空时用类型默认值
     */
    public RegisteredClient.Builder toClient(String clientId, String encodedSecret,
                                             String clientName, List<String> scopes,
                                             String redirectUri) {
        RegisteredClient.Builder b = RegisteredClient.withId(java.util.UUID.randomUUID().toString())
                .clientId(clientId)
                .clientSecret(encodedSecret)
                .clientName(clientName)
                .clientAuthenticationMethod(
                        org.springframework.security.oauth2.core.ClientAuthenticationMethod
                                .CLIENT_SECRET_BASIC);

        for (AuthorizationGrantType gt : grantTypes()) {
            b.authorizationGrantType(gt);
        }
        for (String s : effectiveScopes(scopes)) {
            b.scope(s);
        }
        if (needsRedirectUri && redirectUri != null && !redirectUri.isBlank()) {
            b.redirectUri(redirectUri);
        }

        b.clientSettings(ClientSettings.builder()
                // OAuth 2.1：授权码流程强制 PKCE。机密客户端也不例外——
                // 授权码在浏览器地址栏里出现过，能拦到它就能换令牌
                .requireProofKey(needsRedirectUri)
                .requireAuthorizationConsent(false)
                .build());

        b.tokenSettings(tokenSettings());
        return b;
    }

    /**
     * 这个类型的令牌设置。
     *
     * <p>单独抽出来是因为编辑时要复用：改配置不该顺手把 TTL 改回默认值，
     * 但类型变了 TTL 又该跟着变（比如从 Web 改成渠道，30 分钟该变 5 分钟）。
     *
     * <p>不透明引用令牌：JWT 会把权限与组织写进令牌里，而改权限要等令牌过期
     * 才生效——那对"撤销一个离职员工的权限"是不可接受的。
     */
    public TokenSettings tokenSettings() {
        return TokenSettings.builder()
                .accessTokenFormat(OAuth2TokenFormat.REFERENCE)
                .accessTokenTimeToLive(tokenTtl())
                .build();
    }

    /**
     * 这个类型对应的 grant types。
     *
     * <p>自定义 grant 的字符串直接写字面量而不是引用别的模块的常量：
     * 那几个常量在 {@code channel} / {@code embed} / {@code agentproxy} 包里，
     * 而本类在 {@code app} 包——引用它们会形成循环依赖（那些 Provider 需要
     * 本类的类型来判断边界）。字面量重复的代价由
     * {@code AppTypeTest} 断言它与真实常量一致来兜。
     */
    public List<AuthorizationGrantType> grantTypes() {
        return switch (this) {
            case WEB_APP -> List.of(AuthorizationGrantType.AUTHORIZATION_CODE,
                    AuthorizationGrantType.REFRESH_TOKEN);
            case SERVICE -> List.of(AuthorizationGrantType.CLIENT_CREDENTIALS);
            case CHANNEL -> List.of(
                    new AuthorizationGrantType("urn:chatdata:params:oauth:grant-type:channel"));
            case EMBED_HOST -> List.of(
                    new AuthorizationGrantType("urn:chatdata:params:oauth:grant-type:embed"));
            case AGENT -> List.of(
                    new AuthorizationGrantType("urn:chatdata:params:oauth:grant-type:agent-proxy"));
        };
    }

    public Duration tokenTtl() {
        return switch (this) {
            case WEB_APP, SERVICE -> Duration.ofMinutes(30);
            case CHANNEL, EMBED_HOST, AGENT -> Duration.ofMinutes(5);
        };
    }

    /**
     * 类型默认的 scope。填了就用填的。
     *
     * <h2>为什么默认值里没有业务 scope</h2>
     *
     * <p>以前这里给每个 Web / 渠道 / 嵌入 / agent 应用预设
     * {@code ask.read, ask.feedback}——那是拆分期的遗留：IAM 只服务问数。
     *
     * <p>现在 IAM 是独立平台，**它不知道任何应用的业务 scope**。
     * 把问数的 scope 当默认值有两个实打实的问题：
     *
     * <ol>
     *   <li>新接入的应用（比如数据质量）会凭空拿到两个它用不到的 scope。
     *       scope 是资源服务器判能力的依据，多一个就是多一份权限</li>
     *   <li>它把"问数"这个具体应用写死进了平台代码——正是拆分要消除的东西</li>
     * </ol>
     *
     * <p>所以默认只给**平台自己的** scope（IAM 能验证的那些），业务的 scope
     * 由接入方在注册时自己填、自己上报。{@link #SERVICE} 保留
     * {@code iam.principal} 是因为它读的是 IAM 自己的目录接口。
     */
    public List<String> effectiveScopes(List<String> requested) {
        if (requested != null && !requested.isEmpty()) {
            return requested;
        }
        // **一个都不给。**
        //
        // 曾经想给这些类型兜个 iam.principal（"读角色/用户目录"），但那同样是
        // 过度授权：嵌入式宿主、agent 多数只需要换令牌，根本用不到读全量用户目录。
        // 而 iam.principal 恰恰是 IamServiceClientAuth 里明确警告过的那个宽 scope。
        //
        // 空集合有一个显式代价：管理员建应用时不填 scope，这个客户端就申请不到
        // 任何 scope。那是**正确的失败形态**——它逼着接入方想清楚自己要什么，
        // 而不是默默拿到一堆自己都不了解的权限。管理台的 Scope 字段会提示这一点。
        return List.of();
    }

    /** 从已注册的客户端反推类型。用于展示内置客户端。 */
    public static Optional<AppType> infer(RegisteredClient client) {
        var gts = client.getAuthorizationGrantTypes();
        if (gts.contains(new AuthorizationGrantType(
                "urn:chatdata:params:oauth:grant-type:channel"))) {
            return Optional.of(CHANNEL);
        }
        if (gts.contains(new AuthorizationGrantType(
                "urn:chatdata:params:oauth:grant-type:embed"))) {
            return Optional.of(EMBED_HOST);
        }
        if (gts.contains(new AuthorizationGrantType(
                "urn:chatdata:params:oauth:grant-type:agent-proxy"))) {
            return Optional.of(AGENT);
        }
        if (gts.contains(AuthorizationGrantType.CLIENT_CREDENTIALS)) {
            return Optional.of(SERVICE);
        }
        if (gts.contains(AuthorizationGrantType.AUTHORIZATION_CODE)) {
            return Optional.of(WEB_APP);
        }
        return Optional.empty();
    }
}
