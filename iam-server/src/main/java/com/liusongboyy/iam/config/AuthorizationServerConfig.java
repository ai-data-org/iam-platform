package com.liusongboyy.iam.config;

import com.liusongboyy.iam.channel.ChannelGrantType;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.UUID;

/**
 * 授权服务器的存储与客户端注册。
 *
 * <h2>为什么用 JDBC 而不是内存实现</h2>
 *
 * <p>授权码、access token、refresh token 都必须可查、可撤销、可跨实例共享。
 * 内存实现一旦多实例就互相看不见，重启还会丢——那与"不用 JWT、状态可查"的
 * 目标直接冲突。
 *
 * <h2>access token 是不透明的</h2>
 *
 * <p>每个客户端都显式设置 {@link OAuth2TokenFormat#REFERENCE}。
 * 即便令牌生成器里有 JwtGenerator，客户端设置会决定实际签发哪种令牌。
 */
@Configuration
public class AuthorizationServerConfig {

    private static final Logger log = LoggerFactory.getLogger(AuthorizationServerConfig.class);

    @Bean
    public RegisteredClientRepository registeredClientRepository(JdbcTemplate jdbc) {
        return new JdbcRegisteredClientRepository(jdbc);
    }

    @Bean
    public OAuth2AuthorizationService authorizationService(
            JdbcTemplate jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationService(jdbc, clients);
    }

    @Bean
    public OAuth2AuthorizationConsentService authorizationConsentService(
            JdbcTemplate jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationConsentService(jdbc, clients);
    }

    @Bean
    public AuthorizationServerSettings authorizationServerSettings(IamProperties props) {
        return AuthorizationServerSettings.builder()
                .issuer(props.getIssuer())
                .build();
    }

    /**
     * 签名密钥。
     *
     * <p>access token 是不透明的，这里主要供 OIDC 的 id_token 使用。
     * 当前每次启动重新生成：id_token 只在认证那一刻被消费，重启失效可以接受。
     * 启用 OIDC 前要改成从 KMS/密钥库加载，并支持 kid 轮换。
     */
    @Bean
    public JWKSource<SecurityContext> jwkSource() {
        KeyPair pair = generateRsaKey();
        RSAKey key = new RSAKey.Builder((RSAPublicKey) pair.getPublic())
                .privateKey((RSAPrivateKey) pair.getPrivate())
                .keyID(UUID.randomUUID().toString())
                .build();
        return new ImmutableJWKSet<>(new JWKSet(key));
    }

    private static KeyPair generateRsaKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("无法生成授权服务器签名密钥", e);
        }
    }

    /**
     * 首次启动注册内置客户端；已存在或没配密钥则跳过。
     *
     * <h2>没配密钥必须跳过，不能抛</h2>
     *
     * <p>以前这里是「缺 secret 就抛 {@code IllegalStateException}」。那意味着
     * 一个**完全独立、没接问数**的 IAM 部署会因为没设 {@code IAM_BFF_SECRET}
     * 而起不来——平台把一个它并不需要的应用设成了启动前提。
     *
     * <p>内置客户端是**可选的便利**：它们分别对应「网关 BFF / 只读目录服务 /
     * IM 渠道 / A2A agent」四种接入形态。谁需要，谁就配那个密钥；
     * 不配就是不使用这种形态，那不构成错误。
     *
     * <p>真正必需的数据（第一个超管、内置角色）由 {@code bootstrap-admin}
     * profile 负责，不在这里。
     *
     * <h2>不覆盖已有记录</h2>
     *
     * <p>管理员可能已经轮换过 secret，启动时覆盖会把线上客户端踢掉。
     */
    @Bean
    public ApplicationRunner seedClients(RegisteredClientRepository clients,
                                         IamProperties props,
                                         PasswordEncoder passwordEncoder) {
        return args -> {
            seedBff(clients, props, passwordEncoder);
            seedResource(clients, props, passwordEncoder);
            seedChannel(clients, props, passwordEncoder);
            seedAgentMesh(clients, props, passwordEncoder);
        };
    }

    /**
     * 缺密钥时跳过并记一笔，返回 true 表示「调用方应当直接返回」。
     *
     * <p>日志用 INFO 而不是 WARN：没配一个可选客户端是正常状态，
     * 用 WARN 会让每个全新部署的日志第一屏都是黄字。
     */
    private static boolean skipped(String secret, String clientId) {
        if (secret != null && !secret.isBlank()) {
            return false;
        }
        log.info("未配置内置客户端 {} 的密钥，跳过。需要这种接入形态时设置对应环境变量即可",
                clientId);
        return true;
    }

    private static void seedBff(RegisteredClientRepository clients, IamProperties props,
                                PasswordEncoder encoder) {
        if (clients.findByClientId(props.getClients().getBffId()) != null) {
            return;
        }
        String secret = props.getClients().getBffSecret();
        if (skipped(secret, props.getClients().getBffId())) {
            return;
        }
        RegisteredClient client = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(props.getClients().getBffId())
                .clientSecret(encoder.encode(secret))
                .clientName("Web BFF")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUri(props.getClients().getBffRedirectUri())
                .scope("ask.read")
                .scope("ask.feedback")
                .clientSettings(ClientSettings.builder()
                        // OAuth 2.1：授权码流程强制 PKCE；BFF 是机密客户端也不例外
                        .requireProofKey(true)
                        .requireAuthorizationConsent(false)
                        .build())
                .tokenSettings(referenceTokens())
                .build();
        clients.save(client);
        log.info("已注册 OAuth 客户端：{}", client.getClientId());
    }

    private static void seedResource(RegisteredClientRepository clients, IamProperties props,
                                     PasswordEncoder encoder) {
        if (clients.findByClientId(props.getClients().getResourceId()) != null) {
            return;
        }
        String secret = props.getClients().getResourceSecret();
        if (skipped(secret, props.getClients().getResourceId())) {
            return;
        }
        RegisteredClient client = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(props.getClients().getResourceId())
                .clientSecret(encoder.encode(secret))
                .clientName("资源服务器")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope("iam.principal")
                .tokenSettings(referenceTokens())
                .build();
        clients.save(client);
        log.info("已注册 OAuth 客户端：{}", client.getClientId());
    }

    /**
     * 渠道机器人（飞书/钉钉/企微）。
     *
     * <p>它只能换「已绑定用户」的令牌——权限边界在
     * {@code ChannelGrantAuthenticationProvider} 里，不在这里。
     *
     * <p>代表用户时它能申请的就是接入方给的业务 scope——渠道不该比浏览器
     * 多任何能力：它能看到的，就是那个人在 Web 上能看到的。
     *
     * <p>除此之外它还有一条 {@code client_credentials}——<b>不是为了代表用户，
     * 而是为了查"这个 open_id 是谁"</b>。那条路只带 {@code iam.identity}：
     * 能问单个外部 id 的绑定结果，读不到用户目录（那要 {@code iam.principal}）。
     * 两者分开是刻意的，见 {@code IamServiceClientAuth} 的说明。
     */
    private static void seedChannel(RegisteredClientRepository clients, IamProperties props,
                                    PasswordEncoder encoder) {
        if (clients.findByClientId(props.getClients().getChannelId()) != null) {
            return;
        }
        String secret = props.getClients().getChannelSecret();
        if (skipped(secret, props.getClients().getChannelId())) {
            return;
        }
        RegisteredClient client = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(props.getClients().getChannelId())
                .clientSecret(encoder.encode(secret))
                .clientName("渠道机器人")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(ChannelGrantType.CHANNEL)
                // 自查身份用。**不给 iam.principal**——渠道不需要读全量用户目录
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope("ask.read")
                .scope("ask.feedback")
                .scope("iam.identity")
                // 渠道不签发 refresh token，但 settings 仍是 reference——
                // 决定 access token 的格式
                .tokenSettings(TokenSettings.builder()
                        .accessTokenFormat(OAuth2TokenFormat.REFERENCE)
                        // 5 分钟。渠道拿到就立刻用，不需要长命；短 TTL 削弱泄露影响面
                        .accessTokenTimeToLive(Duration.ofMinutes(5))
                        .build())
                .build();
        clients.save(client);
        log.info("已注册 OAuth 客户端：{}", client.getClientId());
    }

    /**
     * Agent mesh（A2A 入口）。
     *
     * <p>它能换的是「被代理用户」的令牌——边界在
     * {@code AgentProxyAuthenticationProvider}：用户必须在
     * {@code iam_agent_grant} 里授权过这个 agent。
     *
     * <p>scope 与 BFF / channel 相同：agent 不该比人能看到更多。
     */
    private static void seedAgentMesh(RegisteredClientRepository clients, IamProperties props,
                                      PasswordEncoder encoder) {
        if (clients.findByClientId(props.getClients().getAgentMeshId()) != null) {
            return;
        }
        String secret = props.getClients().getAgentMeshSecret();
        if (skipped(secret, props.getClients().getAgentMeshId())) {
            return;
        }
        RegisteredClient client = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(props.getClients().getAgentMeshId())
                .clientSecret(encoder.encode(secret))
                .clientName("Agent Mesh（A2A）")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(com.liusongboyy.iam.agentproxy.AgentProxyGrantType.AGENT_PROXY)
                .scope("ask.read")
                .scope("ask.feedback")
                .tokenSettings(TokenSettings.builder()
                        .accessTokenFormat(OAuth2TokenFormat.REFERENCE)
                        // 5 分钟：mesh 拿到就立刻用，短 TTL 削弱泄露影响面
                        .accessTokenTimeToLive(Duration.ofMinutes(5))
                        .build())
                .build();
        clients.save(client);
        log.info("已注册 OAuth 客户端：{}", client.getClientId());
    }

    private static TokenSettings referenceTokens() {
        return TokenSettings.builder()
                .accessTokenFormat(OAuth2TokenFormat.REFERENCE)
                .accessTokenTimeToLive(Duration.ofMinutes(30))
                .refreshTokenTimeToLive(Duration.ofDays(14))
                // OAuth 2.1：刷新即轮换，旧的立即失效
                .reuseRefreshTokens(false)
                .build();
    }
}
