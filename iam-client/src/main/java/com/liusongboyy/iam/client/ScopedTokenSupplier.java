package com.liusongboyy.iam.client;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

/**
 * 服务身份令牌（client_credentials），**scope 可指定**，带进程内缓存。
 *
 * <h2>与 {@link ServiceTokenSupplier} 的区别</h2>
 *
 * <p>那个写死 {@code iam.principal}——它是给"读角色/用户目录"用的。
 * 而不同的服务间调用需要不同的 scope：
 *
 * <table>
 *   <tr><th>用途</th><th>scope</th></tr>
 *   <tr><td>读角色 / 用户目录</td><td>{@code iam.principal}</td></tr>
 *   <tr><td>权限上报</td><td>{@code iam.permission.report}</td></tr>
 *   <tr><td>解析外部身份</td><td>{@code iam.identity}</td></tr>
 * </table>
 *
 * <p><b>不共用一个大的 scope。</b>给多了不是"方便"，是让一次密钥泄露的后果变大。
 */
final class ScopedTokenSupplier {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient client;
    private final String clientId;
    private final String clientSecret;
    private final String scope;

    private volatile String accessToken;
    private volatile Instant accessTokenExpiry = Instant.EPOCH;

    ScopedTokenSupplier(RestClient client, String clientId, String clientSecret, String scope) {
        this.client = client;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.scope = scope;
    }

    /**
     * 当前可用的令牌，必要时换一个新的。
     *
     * <p>密钥缺失时在**这里**就失败，而不是发一个空密码过去等 401：
     * 401 会被上层当成"IAM 拒绝了我们"，而真实原因是本地没配环境变量。
     */
    synchronized String token() {
        if (accessToken != null && Instant.now().isBefore(accessTokenExpiry)) {
            return accessToken;
        }
        if (clientSecret == null || clientSecret.isBlank()) {
            throw new IllegalStateException(
                    "未配置 chatdata.iam.client-secret（环境变量 IAM_RESOURCE_SECRET），"
                            + "无法以服务身份调用 IAM");
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("scope", scope);

        String basic = Base64.getEncoder().encodeToString(
                (clientId + ":" + clientSecret).getBytes(StandardCharsets.UTF_8));

        Map<String, Object> body = client.post()
                .uri("/oauth2/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header(HttpHeaders.AUTHORIZATION, "Basic " + basic)
                .body(form)
                .retrieve()
                .body(MAP_TYPE);
        if (body == null || body.get("access_token") == null) {
            throw new IllegalStateException("IAM 未返回 access_token");
        }
        this.accessToken = String.valueOf(body.get("access_token"));
        long expiresIn = body.get("expires_in") instanceof Number n ? n.longValue() : 300;
        // 提前 30 秒视为过期：卡在到期那一刻用会因时钟偏差拿到过期令牌，
        // 请求随即 401——而错误信息看起来像"权限问题"
        this.accessTokenExpiry = Instant.now().plusSeconds(Math.max(30, expiresIn - 30));
        return this.accessToken;
    }
}
