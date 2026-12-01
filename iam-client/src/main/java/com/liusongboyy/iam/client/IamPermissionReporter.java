package com.liusongboyy.iam.client;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 权限上报：应用把自己的权限清单推给 IAM。
 *
 * <h2>为什么由应用上报</h2>
 *
 * <p>权限码是代码的一部分——{@code @PreAuthorize("@perm.has('ask.admin.models')")}
 * 写在应用的控制器上，那个字符串就是事实。由 IAM 维护必然漂移：
 * IAM 里写 {@code ask.admin.model}（少个 s），权限永远不生效，
 * 而症状是"按钮点了 403"，没人会想到去 IAM 查拼写。
 *
 * <h2>scope 是 {@code iam.permission.report}，不是 {@code iam.principal}</h2>
 *
 * <p>后者能读全量用户目录，而上报只需要写自己的权限清单。
 * 给多了不是"方便"，是让一次密钥泄露的后果变大。
 *
 * <h2>两个超时必须设</h2>
 *
 * <p>{@code RestClient.builder()} 默认没有连接与读取超时。本类通常被
 * {@code ApplicationRunner} 在**启动路径**上调用，一个不响应的 IAM 会让
 * 启动线程永久阻塞——表现是 {@code Started} 打出来了但
 * {@code /actuator/health} 永远是 {@code OUT_OF_SERVICE}。
 *
 * <p>这个坑实测踩过（渠道读角色目录），所以这里显式设。
 */
public class IamPermissionReporter {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private final RestClient client;
    private final String appCode;
    /** 应用显示名，用作导航分组标题。可空：为空时退回 appCode。 */
    private final String appName;
    private final ScopedTokenSupplier tokens;

    /**
     * 不带上报时的导航分组名。等价于把 {@code appName} 传 null。
     *
     * @param iamBaseUrl   IAM 地址，如 {@code http://127.0.0.1:9000}
     * @param appCode      应用编码，必须与 IAM 里 {@code iam_app} 的一致
     * @param clientId     服务客户端
     * @param clientSecret 服务客户端密钥；缺失时在**调用时**报错，
     *                     而不是发个空密码过去等 401
     */
    public IamPermissionReporter(String iamBaseUrl, String appCode,
                                 String clientId, String clientSecret) {
        this(iamBaseUrl, appCode, null, clientId, clientSecret);
    }

    /**
     * @param appName 应用显示名，用作导航分组的标题。可为空——为空时用 appCode
     */
    public IamPermissionReporter(String iamBaseUrl, String appCode, String appName,
                                 String clientId, String clientSecret) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(READ_TIMEOUT);

        this.client = RestClient.builder()
                .baseUrl(stripTrailingSlash(iamBaseUrl))
                .requestFactory(factory)
                .build();
        this.appCode = appCode;
        this.appName = appName;
        this.tokens = new ScopedTokenSupplier(client, clientId, clientSecret,
                "iam.permission.report");
    }

    /**
     * 上报全量清单。
     *
     * @return IAM 的处理结果
     * @throws IllegalStateException IAM 不可用、凭据缺失或响应无法解析
     */
    public Result report(String appVersion, List<Item> items) {
        return report(appVersion, items, List.of());
    }

    /**
     * 上报权限清单与管理页导航。
     *
     * <p>两者一起上报而不是分成两个接口：它们是同一份代码的产物
     * （应用的路由表里一页管理页同时声明了 path 与 permission）。
     * 分开就要发两次请求、处理两个失败态，而且第二份迟早会漏报。
     *
     * @param nav 管理页导航。**可以为空**——没有管理页的应用不上报
     */
    public Result report(String appVersion, List<Item> items, List<NavEntry> nav) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("appVersion", appVersion);
        body.put("permissions", items.stream().map(IamPermissionReporter::toPayload).toList());
        if (nav != null && !nav.isEmpty()) {
            // IAM 侧的导航分组是「分组 → 项」。现在只支持一个分组：
            // 一个应用的管理台就是一个导航带，拆成多个分组没有实际场景
            body.put("nav", Map.of("sections", List.of(Map.of(
                    "label", navLabel(items),
                    "items", nav.stream().map(IamPermissionReporter::navPayload).toList()))));
        }

        Map<String, Object> response;
        try {
            response = client.post()
                    .uri("/iam/permissions/{appCode}/report", appCode)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.token())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (RestClientResponseException e) {
            // IAM 明确拒绝（前缀不对、parent 不存在…）。把它的原话带出来——
            // 那句话是给接入方看的，比"上报失败"有用得多
            throw new IllegalStateException(
                    "IAM 拒绝了权限上报（HTTP " + e.getStatusCode().value() + "）："
                            + e.getResponseBodyAsString(), e);
        } catch (RuntimeException e) {
            if (e instanceof IllegalStateException) {
                throw e;
            }
            throw new IllegalStateException("权限上报失败：" + e.getMessage(), e);
        }

        if (response == null || !(response.get("data") instanceof Map<?, ?> data)) {
            // 结构不对时不能静默成功——那会让"上报了个空"看起来像成功
            throw new IllegalStateException("IAM 的响应结构不符合预期：" + response);
        }
        return new Result(intOf(data.get("pendingAdded")),
                intOf(data.get("updated")), intOf(data.get("unchanged")));
    }

    /**
     * 导航分组的标题。
     *
     * <p><b>用应用名，不做任何字符串处理。</b>以前的实现取第一个 MODULE 的 label
     * 再去掉「管理台」三个字——那是照着问数的目录形状写的约定
     * （「问数管理台」→「问数」）。它有两个问题：
     *
     * <ul>
     *   <li>把一种命名习惯固化成了平台规则：不叫「…管理台」的应用拿不到期望的分组名</li>
     *   <li>假设角色/模块的显示名可以被随意裁剪，而它可能被管理员改成
     *       任何样子（改完之后分组名就不是它了）</li>
     * </ul>
     *
     * <p>调用方本来就要给自己起名（{@code appName}），直接用那个。
     * 没给就用 appCode——分组标题缺失比标题不好看更糟。
     */
    private String navLabel(List<Item> items) {
        if (appName != null && !appName.isBlank()) {
            return appName;
        }
        return appCode.toUpperCase(java.util.Locale.ROOT);
    }

    private static Map<String, Object> navPayload(NavEntry e) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("label", e.label());
        out.put("path", e.path());
        if (e.permission() != null && !e.permission().isBlank()) {
            out.put("permission", e.permission());
        }
        if (e.anyPermission() != null && !e.anyPermission().isEmpty()) {
            out.put("anyPermission", e.anyPermission());
        }
        return out;
    }

    private static Map<String, Object> toPayload(Item item) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", item.code());
        out.put("label", item.label());
        out.put("kind", item.kind());
        if (item.parent() != null && !item.parent().isBlank()) {
            out.put("parent", item.parent());
        }
        out.put("sensitive", item.sensitive());
        return out;
    }

    private static int intOf(Object v) {
        return v instanceof Number n ? n.intValue() : 0;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /**
     * 一个权限项。
     *
     * @param kind     {@code MODULE} / {@code PAGE} / {@code ACTION} / {@code DATA}
     * @param parent   显式给，不从 code 推导（见 IAM 侧 {@code PermissionReportingService}）
     */
    public record Item(String code, String label, String kind, String parent,
                       boolean sensitive) {
    }

    /**
     * 一个管理页导航项。
     *
     * @param path 浏览器真实路径（含 {@code /app} 前缀）。IAM 渲染的是
     *             {@code <a href>}，它不知道也不该知道应用怎么部署
     */
    public record NavEntry(String label, String path, String permission,
                           List<String> anyPermission) {
        public NavEntry {
            anyPermission = anyPermission == null ? List.of() : List.copyOf(anyPermission);
        }
    }

    /** IAM 的处理结果。 */
    public record Result(int pendingAdded, int updated, int unchanged) {
        /** 全部是已知码（没有需要审核的新码）。 */
        public boolean allKnown() {
            return pendingAdded == 0;
        }
    }
}
