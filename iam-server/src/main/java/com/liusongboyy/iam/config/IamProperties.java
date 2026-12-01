package com.liusongboyy.iam.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * IAM 的部署配置。
 *
 * <p><strong>密钥没有默认值。</strong>客户端 secret 缺失时启动失败，
 * 而不是用一个开发默认值悄悄跑起来——那会一路带到生产。
 */
@ConfigurationProperties(prefix = "iam")
public class IamProperties {

    /** 当前部署服务的租户。短期只有一个。 */
    private String tenant = "t_default";

    /** 授权服务器对外的 issuer，必须与客户端实际访问的地址一致。 */
    private String issuer = "http://127.0.0.1:9000";

    private final Clients clients = new Clients();

    private final FunctionalPermissions functionalPermissions = new FunctionalPermissions();

    public String getTenant() {
        return tenant;
    }

    public void setTenant(String tenant) {
        this.tenant = tenant;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public Clients getClients() {
        return clients;
    }

    public FunctionalPermissions getFunctionalPermissions() {
        return functionalPermissions;
    }

    /**
     * 功能权限（页面 / 按钮 / tab）的开关与缓存。
     *
     * <p><strong>这个开关是回滚闸。</strong>关闭后管理面退回旧的粗粒度角色判据。
     * 存在的理由：这套改动把粗粒度的角色门槛换成了逐项判定，一旦回滚，
     * 接入方的管理面会整体 403——那时需要一个不需要改代码就能退回去的开关。
     *
     * <p><b>回滚角色是可以配的</b>（{@link #rollbackRole}）。以前写死
     * {@code chat2bi}——那是问数的业务角色，放在独立 IAM 里意味着：
     * 没有接入问数的部署上，一旦关掉功能权限，**所有人都进不去管理台**。
     * 现在默认用平台自己的 {@code super_admin}。
     */
    public static class FunctionalPermissions {

        /** 关闭后 {@code @perm.has(...)} 一律放行，过滤链改用 {@link #rollbackRole}。 */
        private boolean enabled = true;

        /**
         * 回滚后管理面要求的角色。
         *
         * <p>默认是平台自己的内置超管，不是某个接入应用的业务角色——
         * 后者会让"没有接入那个应用的部署"在回滚时无人能进管理台。
         */
        private String rollbackRole = "super_admin";

        /**
         * 权限解析缓存秒数。
         *
         * <p>它就是"改完角色权限多久生效"的上限。默认 5 秒——这是一处 UI 判定，
         * 不值得更慢。
         */
        private long cacheSeconds = 5;

        public boolean isEnabled() {
            return enabled;
        }

        public String getRollbackRole() {
            return rollbackRole;
        }

        public void setRollbackRole(String rollbackRole) {
            this.rollbackRole = rollbackRole;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getCacheSeconds() {
            return cacheSeconds;
        }

        public void setCacheSeconds(long cacheSeconds) {
            this.cacheSeconds = cacheSeconds;
        }
    }

    /**
     * 内置客户端。
     *
     * <h2>默认 id 是平台自己的名字，不是某个接入应用的</h2>
     *
     * <p>以前默认 {@code chatdata-web-bff} / {@code ask-resource-server}——
     * 那是问数的客户端名被写成了平台的默认值。一个独立 IAM 平台用下游应用的
     * 名字命名自己的默认客户端，会让管理员在应用列表里看到一堆不认识的东西，
     * 也意味着"换一个部署要改代码"。
     *
     * <p>它们都是**可选**的：没配密钥就跳过（见
     * {@code AuthorizationServerConfig.seedClients}）。所有 id 与密钥都能用
     * 环境变量覆盖，既有部署沿用旧名字即可。
     */
    public static class Clients {

        /**
         * Web BFF 客户端：浏览器授权码流程的会话载体。
         *
         * <p>一个部署如果要用 BFF 模式接入 Web 应用，就配 {@code IAM_BFF_SECRET}。
         */
        private String bffId = "iam-bff";
        private String bffSecret;
        private String bffRedirectUri = "http://127.0.0.1:8080/bff/callback";

        /** 只读目录服务客户端：读角色 / 用户目录。对应 {@code /iam/policy/**}。 */
        private String resourceId = "iam-directory";
        private String resourceSecret;

        /**
         * Channel 客户端（飞书/钉钉/企微机器人）。
         *
         * <p>它用自定义 grant 换取「代表某个已绑定用户」的令牌。
         * 与资源服务器的区别：资源服务器证明"我是可信服务"，
         * channel 还要证明"这个用户确实绑定在我的渠道上"——见 ChannelGrantAuthenticationProvider。
         */
        private String channelId = "iam-channel";
        private String channelSecret;

        /**
         * Agent mesh 客户端（A2A 入口）。
         *
         * <p>与 channel 分开注册而不是复用：两者的信任边界不同——
         * channel 面向「飞书推送的人」，mesh 面向「公司内其他 agent」。
         * 共用一个客户端，出问题时分不清是谁在冒充。
         */
        private String agentMeshId = "iam-agent-mesh";
        private String agentMeshSecret;

        public String getBffId() {
            return bffId;
        }

        public void setBffId(String bffId) {
            this.bffId = bffId;
        }

        public String getBffSecret() {
            return bffSecret;
        }

        public void setBffSecret(String bffSecret) {
            this.bffSecret = bffSecret;
        }

        public String getBffRedirectUri() {
            return bffRedirectUri;
        }

        public void setBffRedirectUri(String bffRedirectUri) {
            this.bffRedirectUri = bffRedirectUri;
        }

        public String getResourceId() {
            return resourceId;
        }

        public void setResourceId(String resourceId) {
            this.resourceId = resourceId;
        }

        public String getResourceSecret() {
            return resourceSecret;
        }

        public void setResourceSecret(String resourceSecret) {
            this.resourceSecret = resourceSecret;
        }

        public String getChannelId() {
            return channelId;
        }

        public void setChannelId(String channelId) {
            this.channelId = channelId;
        }

        public String getChannelSecret() {
            return channelSecret;
        }

        public String getAgentMeshId() {
            return agentMeshId;
        }

        public void setAgentMeshId(String agentMeshId) {
            this.agentMeshId = agentMeshId;
        }

        public String getAgentMeshSecret() {
            return agentMeshSecret;
        }

        public void setAgentMeshSecret(String agentMeshSecret) {
            this.agentMeshSecret = agentMeshSecret;
        }

        public void setChannelSecret(String channelSecret) {
            this.channelSecret = channelSecret;
        }
    }
}
