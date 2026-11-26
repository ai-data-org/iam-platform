package com.liusongboyy.iam.app;

import com.liusongboyy.iam.admin.IamAdminException;
import com.liusongboyy.iam.common.PageQuery;
import com.liusongboyy.iam.common.PagedResult;
import com.liusongboyy.iam.config.IamProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 应用注册：建 OAuth 客户端 + 建 {@code iam_app} 记录。
 *
 * <h2>为什么两者必须一起建</h2>
 *
 * <p>只建客户端，管理台看不见它（那是现在的状态：5 个客户端全靠手写 SQL）；
 * 只建 {@code iam_app}，应用换不到令牌。所以在一个事务里建，任一失败都回滚。
 *
 * <h2>密钥只显示一次</h2>
 *
 * <p>创建 / 重置时返回明文 {@code client_secret}，**之后任何接口都不再返回**——
 * 库里只存 BCrypt 哈希。
 *
 * <p>这不是"最佳实践"式的啰嗦：如果一个密钥可以被反复读出，那它就不是密钥，
 * 而是一个普通的配置项，泄露时无法追溯是哪个环节漏的。只显示一次，
 * 意味着"谁在什么时候建了这个应用"这件事有意义。
 *
 * <h2>内置客户端可见但不可改</h2>
 *
 * <p>{@code seedClients} 建的那几个（bff / resource / channel / mesh）不在
 * {@code iam_app} 里，但列表必须显示它们——否则管理员会以为「只有 2 个应用」，
 * 而实际有 5 个客户端在换令牌。**看不见的客户端是最危险的那种。**
 */
@Service
public class AdminAppService {

    private static final Logger log = LoggerFactory.getLogger(AdminAppService.class);

    /**
     * app_code 的形状：小写字母开头，2–16 位，只含小写字母、数字、下划线。
     *
     * <p>它会被拼进权限码（{@code <appCode>.admin.models}），所以不能有
     * 点号（会破坏分段）、不能有大写（权限码全小写）。
     */
    private static final Pattern CODE_PATTERN = Pattern.compile("[a-z][a-z0-9_]{1,15}");

    /**
     * 保留字：不能被新应用占用。
     *
     * <ul>
     *   <li>{@code iam} —— IAM 自己的权限码前缀，被别的应用占走就冲突了</li>
     *   <li>{@code oauth2} —— 协议路径前缀，出现在 URL 里</li>
     * </ul>
     */
    private static final Set<String> RESERVED_CODES = Set.of("iam", "oauth2");

    private final AppMapper apps;
    private final RegisteredClientRepository clients;
    private final PasswordEncoder encoder;
    private final IamProperties properties;
    private final SecureRandom random = new SecureRandom();

    public AdminAppService(AppMapper apps, RegisteredClientRepository clients,
                           PasswordEncoder encoder, IamProperties properties) {
        this.apps = apps;
        this.clients = clients;
        this.encoder = encoder;
        this.properties = properties;
    }

    /**
     * 列表：{@code iam_app} 里的记录 + 没被引用的内置客户端。
     *
     * <p>内置客户端标 {@code builtin=true}，前端据此禁用编辑/删除按钮。
     * 后端也会拒绝（见 {@link #update} 等），前端的禁用只是别让人白点一次。
     */
    /**
     * 分页列表。
     *
     * <h2>为什么内置客户端让分页变复杂</h2>
     *
     * <p>内置客户端不在 {@code iam_app} 里（它们由 {@code seedClients} 创建），
     * 所以 SQL 分页只能覆盖"托管应用"。这里做的是**合并空间分页**：
     *
     * <ol>
     *   <li>托管应用按 SQL 过滤，得到 {@code managedTotal} 与当前页的行</li>
     *   <li>内置客户端数量最多四个，直接读出来在内存里按同一套条件过滤</li>
     *   <li>总数 = 两者之和；偏移越过 {@code managedTotal} 时，这一页完全由
     *       内置客户端组成</li>
     * </ol>
     *
     * <p>内置永远排在最后（与之前"内置是背景信息"的排序一致），所以这个
     * 合并不会把托管应用挤出当前页。
     */
    public PagedResult<AppView> list(int page, int size, String keyword,
                                     String appType, Boolean enabled) {
        String tenant = properties.getTenant();
        int pageSize = PageQuery.pageSize(size);
        int requestedPage = PageQuery.requestedPage(page);
        String typeFilter = normalizeTypeFilter(appType);
        String like = PageQuery.likePattern(keyword);

        long managedTotal = apps.countPage(tenant, typeFilter, enabled, like);

        List<AppView> builtins = matchingBuiltins(tenant, keyword, typeFilter, enabled);
        long total = managedTotal + builtins.size();
        if (total == 0) {
            return PagedResult.empty(requestedPage, pageSize);
        }

        int actualPage = PageQuery.actualPage(requestedPage, total, pageSize);
        long offset = PageQuery.offset(actualPage, pageSize);

        // 托管应用：只有偏移还落在托管区间里才去查。
        // limit 要再按剩余量夹一次，否则偏移贴在边界时会把内置的位置也算进去
        List<AppView> items = new ArrayList<>(pageSize);
        long managedLimit = Math.max(0, Math.min(pageSize, managedTotal - offset));
        if (managedLimit > 0) {
            items.addAll(toViews(
                    apps.selectPage(tenant, typeFilter, enabled, like,
                            (int) managedLimit, Math.max(0, offset)),
                    List.of()));
        }
        // 内置：偏移越过托管总数之后的部分从这里取
        long builtinStart = Math.max(0, offset - managedTotal);
        if (builtinStart < builtins.size()) {
            long end = Math.min(builtins.size(), builtinStart + (pageSize - items.size()));
            items.addAll(builtins.subList((int) builtinStart, (int) end));
        }
        return new PagedResult<>(items, total, actualPage, pageSize);
    }

    /**
     * 全量应用（托管 + 内置），**不分页**。
     *
     * <p>只给编辑弹窗的「共用客户端」提示用：那必须看到全部应用，
     * 共用方在别页时提示会凭空消失，而改 Scope 照样连带影响它。
     *
     * <p>别把它当成绕过分页的后门——应用规模是十级，但增长后要留意。
     */
    public List<AppView> options() {
        String tenant = properties.getTenant();
        return toViews(apps.selectAll(tenant),
                builtinClients(new HashSet<>(apps.selectClaimedClientIds(tenant))));
    }

    /** 顶部统计。只算托管应用，与列表口径分开（内置没有"停用"这个动作）。 */
    public AppStats stats() {
        AppMapper.AppStatsRow row = apps.selectStats(properties.getTenant());
        return new AppStats(row.total(), row.enabled(), row.disabled(), row.owners());
    }

    /**
     * 与筛选条件匹配的内置客户端。
     *
     * <p>内置只有名字与 clientId 可以拿来筛：它们没有应用编码（显示为 {@code —}）、
     * 没有负责人，也没有"停用"状态。按 {@code enabled=true} 筛时它们仍然出现——
     * 它们是活着的客户端，藏起来比显示更危险。
     */
    private List<AppView> matchingBuiltins(String tenant, String keyword,
                                           String typeFilter, Boolean enabled) {
        List<AppView> all = builtinClients(new HashSet<>(apps.selectClaimedClientIds(tenant)));
        String kw = keyword == null ? null : keyword.trim().toLowerCase(Locale.ROOT);
        return all.stream()
                .filter(a -> enabled == null || enabled)
                .filter(a -> typeFilter == null || a.appType().name().equals(typeFilter))
                .filter(a -> kw == null || kw.isEmpty()
                        || a.name().toLowerCase(Locale.ROOT).contains(kw)
                        || (a.clientId() != null
                            && a.clientId().toLowerCase(Locale.ROOT).contains(kw))
                        || (a.description() != null
                            && a.description().toLowerCase(Locale.ROOT).contains(kw)))
                // 稳定排序：内置按 id 是不对的（负 id，-1、-2…），按 clientId 排
                .sorted(Comparator.comparing(AppView::clientId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private List<AppView> toViews(List<AppRow> managed, List<AppView> builtins) {
        String tenant = properties.getTenant();
        List<AppView> out = new ArrayList<>(managed.size() + builtins.size());
        for (AppRow a : managed) {
            out.add(AppView.of(a, apps.countRolesByCodePrefix(tenant, a.appCode()),
                    lookupClient(a.clientId())));
        }
        out.addAll(builtins);
        return out;
    }

    /**
     * 类型筛选：空 = 不筛；非法值报错。
     *
     * <p>静默忽略会让界面显示"全部类型"却少了应用——那看起来像应用被删了。
     */
    private static String normalizeTypeFilter(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return AppType.parse(raw).name();
        } catch (IllegalArgumentException e) {
            throw new IamAdminException(e.getMessage());
        }
    }

    /**
     * 内置客户端（{@code seedClients} 建的那些）。
     *
     * <p>{@code id} 用负数：它们是"虚拟"行，没有 {@code iam_app.id}。
     * 前端拿负 id 去调编辑接口时，后端会按"不存在"拒绝——
     * 比返回一个真实 id 然后误改别的东西安全。
     */
    private List<AppView> builtinClients(Set<String> claimed) {
        List<AppView> out = new ArrayList<>();
        long fakeId = -1;
        for (String clientId : knownBuiltinIds()) {
            RegisteredClient c = clients.findByClientId(clientId);
            if (c == null || claimed.contains(clientId)) {
                continue;
            }
            AppType type = AppType.infer(c).orElse(AppType.SERVICE);
            // 内置客户端一律显示为启用：它们由配置创建，停用要走配置
            out.add(AppView.builtin(fakeId--, c.getClientName(), describeBuiltin(clientId),
                    type, clientId, true, c));
        }
        return out;
    }

    /**
     * 内置客户端的 id 清单。
     *
     * <p>从 {@code IamProperties} 读而不是硬编码：那些 id 是可配置的，
     * 硬编码会在改配置后失配（表现为"内置客户端不见了"）。
     */
    private List<String> knownBuiltinIds() {
        var c = properties.getClients();
        List<String> ids = new ArrayList<>();
        for (String id : List.of(c.getBffId(), c.getResourceId(),
                c.getChannelId(), c.getAgentMeshId())) {
            if (id != null && !id.isBlank()) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static String describeBuiltin(String clientId) {
        return switch (clientId) {
            case "chatdata-web-bff" -> "网关 BFF：浏览器授权码流程的会话载体";
            case "ask-resource-server" -> "问数服务身份：读角色/用户目录";
            case "channel-bot" -> "IM 渠道：换「代表已绑定用户」的令牌";
            case "agent-mesh" -> "A2A agent：换「被代理用户」的令牌";
            default -> "内置客户端";
        };
    }

    /** 详情。内置客户端也能查（用负 id 或 client_id）。 */
    public AppView get(long id) {
        if (id < 0) {
            throw new IamAdminException("内置客户端没有详情页，请在列表中查看");
        }
        AppRow row = apps.selectById(properties.getTenant(), id);
        if (row == null) {
            throw new IamAdminException("应用不存在：id=" + id);
        }
        return AppView.of(row, apps.countRolesByCodePrefix(
                properties.getTenant(), row.appCode()),
                lookupClient(row.clientId()));
    }

    /**
     * 新建。
     *
     * @return 含**一次性明文密钥**的结果。调用方要立刻展示给管理员，
     *         之后再也拿不到
     */
    @Transactional(rollbackFor = Exception.class)
    public Created create(AppInputs.AppCreate input) {
        String tenant = properties.getTenant();
        String appCode = requireCode(input.appCode());
        String name = require(input.name(), "应用名称不能为空");
        AppType type = parseType(input.appType());

        if (apps.countByCode(tenant, appCode) > 0) {
            throw new IamAdminException("应用编码已存在：" + appCode);
        }

        String clientId = blankToNull(input.clientId()) == null
                ? appCode + "-app" : input.clientId().trim();
        if (clients.findByClientId(clientId) != null) {
            throw new IamAdminException("客户端 id 已被占用：" + clientId);
        }
        if (type.needsRedirectUri()
                && (input.redirectUri() == null || input.redirectUri().isBlank())) {
            throw new IamAdminException(type.label() + " 必须填回调地址");
        }

        String secret = generateSecret();
        RegisteredClient client = type.toClient(clientId, encoder.encode(secret), name,
                        input.scopes(), input.redirectUri())
                .build();
        clients.save(client);

        Map<String, Object> params = new HashMap<>();
        params.put("tenant", tenant);
        params.put("appCode", appCode);
        params.put("name", name);
        params.put("description", blankToNull(input.description()));
        params.put("appType", type.name());
        params.put("clientId", clientId);
        params.put("enabled", true);
        params.put("owner", blankToNull(input.owner()));
        try {
            apps.insert(params);
        } catch (DuplicateKeyException e) {
            // 事务会回滚掉上面 save 的客户端
            throw new IamAdminException("应用编码或客户端 id 已被占用");
        }

        log.info("新建应用：appCode={} type={} clientId={}", appCode, type, clientId);
        return new Created(appCode, clientId, secret);
    }

    /**
     * 编辑。
     *
     * <h2>能改什么，不能改什么</h2>
     *
     * <table>
     *   <tr><th>字段</th><th>能改</th><th>为什么</th></tr>
     *   <tr><td>{@code appCode}</td><td>❌</td>
     *       <td>权限码前缀。改了等于该应用所有已分配的权限静默失效</td></tr>
     *   <tr><td>{@code clientId}</td><td>❌</td>
     *       <td>已在接入方配置里写死。改了对方立刻换不到令牌，而且错误是
     *           {@code invalid_client}——看不出是"我们这边改名了"</td></tr>
     *   <tr><td>名称 / 说明 / 负责人 / 启用</td><td>✅</td><td>纯展示</td></tr>
     *   <tr><td>{@code appType}</td><td>✅</td><td>改类型会重建客户端的 grant types</td></tr>
     *   <tr><td>回调地址 / Scope</td><td>✅</td><td>协议配置</td></tr>
     * </table>
     *
     * <h2>改类型与协议配置要动客户端</h2>
     *
     * <p>它们存在 {@code oauth2_registered_client} 里，不是 {@code iam_app} 的列。
     * 所以这里重建客户端——保留 id 与密钥，其余按新类型展开。
     *
     * <p><b>密钥不换。</b>接入方那边配的是旧密钥，改类型时顺手换掉会让
     * 一次"改个配置"变成"对方要重新部署"。
     *
     * <p><b>改类型时清空回调地址的判断要重新做。</b>从 SERVICE 改成 WEB_APP
     * 就必须填回调地址，否则客户端建不出来（Spring 会抛
     * {@code redirectUris cannot be empty}），而那个报错完全指不到"类型变了"。
     */
    @Transactional(rollbackFor = Exception.class)
    public void update(long id, AppInputs.AppUpdate input) {
        AppView current = get(id);

        String name = blankToNull(input.name()) == null ? current.name() : input.name().trim();
        String description = input.description() == null
                ? current.description() : blankToNull(input.description());
        String owner = input.owner() == null ? current.owner() : blankToNull(input.owner());
        boolean nextEnabled = input.enabled() == null ? current.enabled() : input.enabled();
        AppType type = input.appType() == null || input.appType().isBlank()
                ? current.appType() : parseType(input.appType());

        RegisteredClient client = lookupClient(current.clientId());

        // 回调地址：给了就用给的，没给就沿用当前的
        String redirectUri = input.redirectUri() == null
                ? current.redirectUri() : input.redirectUri().trim();
        // scope：给了就用给的，没给就沿用当前的
        List<String> scopes = input.scopes() == null
                ? current.scopes() : input.scopes().stream().filter(s -> !s.isBlank()).toList();

        // 类型需要回调地址时必须有一个——不管是新填的还是沿用的。
        // 这个判断放在这里而不是只放在 create：从 SERVICE 改成 WEB_APP 时
        // 回调地址是空的，不拦就会在 build() 里抛一句与类型无关的话
        if (type.needsRedirectUri() && (redirectUri == null || redirectUri.isBlank())) {
            throw new IamAdminException(
                    "改成「" + type.label() + "」必须填回调地址");
        }

        apps.update(properties.getTenant(), id, name, description, type.name(),
                nextEnabled, owner);

        if (client != null) {
            clients.save(applyConfig(client, type, nextEnabled, redirectUri, scopes));
        } else {
            // 客户端被手工删了：应用记录还在，但换不了令牌。
            // 说出来而不是静默成功——管理员以为改好了，实际那个应用是坏的
            log.info("应用 {} 没有 OAuth 客户端，只更新了 iam_app 记录", current.appCode());
        }
        log.info("更新应用：id={} appCode={} type={}", id, current.appCode(), type);
    }

    /**
     * 把类型与协议配置写回客户端，保留 id 与密钥。
     *
     * <p>为什么是重建而不是改：{@code RegisteredClient.from(client)} 之后调
     * {@code authorizationGrantType(...)} / {@code redirectUri(...)} 都是**追加**，
     * 不是替换——旧值会留着。要移除必须重建。
     *
     * <p>停用状态下不展开真实 grant types：那会让「停用」在编辑一次之后失效。
     */
    private static RegisteredClient applyConfig(RegisteredClient client, AppType type,
                                                boolean enabled, String redirectUri,
                                                List<String> scopes) {
        RegisteredClient.Builder b = RegisteredClient.withId(client.getId())
                .clientId(client.getClientId())
                // 密钥原样保留：改配置不该让接入方重新部署
                .clientSecret(client.getClientSecret())
                .clientName(client.getClientName())
                .clientAuthenticationMethods(m -> m.addAll(client.getClientAuthenticationMethods()))
                .clientSettings(client.getClientSettings())
                .tokenSettings(type.tokenSettings());

        for (String s : type.effectiveScopes(scopes)) {
            b.scope(s);
        }
        if (redirectUri != null && !redirectUri.isBlank()) {
            b.redirectUri(redirectUri);
        }

        if (enabled) {
            for (AuthorizationGrantType gt : type.grantTypes()) {
                b.authorizationGrantType(gt);
            }
        } else {
            b.authorizationGrantType(DISABLED_GRANT);
        }
        return b.build();
    }

    /**
     * 停用 / 启用。
     *
     * <p>停用 = 客户端立刻换不到令牌，但配置与授权关系保留，可恢复。
     * 这是**推荐的做法**，删除只在确实没用过时允许。
     */
    /**
     * 停用 / 启用。
     *
     * <h2>怎么才算真的停用</h2>
     *
     * <p>{@code RegisteredClient} **没有 enabled 字段**——Spring 没提供
     * "注册了但不能用"这个状态。只改 {@code iam_app.enabled} 是假的：
     * 令牌照样能换，管理员以为停用了而实际还能用。
     *
     * <p>所以停用时**清空客户端的 grant types**。效果是：
     *
     * <ul>
     *   <li>换不到新令牌（没有 grant type 就没法授权）</li>
     *   <li>客户端记录还在，已签发的令牌内省仍能查到主体——
     *       不会让在用的用户突然全部 401</li>
     *   <li>可恢复：启用时把原来的 grant types 按类型重新展开</li>
     * </ul>
     *
     * <p>这个做法有个代价：Spring 要求 {@code authorizationGrantTypes} 非空，
     * 所以严格说清空会失败。实际做法是留一个**永远用不到的** grant type——
     * 见 {@link #DISABLED_GRANT}。
     */
    @Transactional(rollbackFor = Exception.class)
    public void setEnabled(long id, boolean enabled) {
        AppView row = get(id);
        apps.updateEnabled(properties.getTenant(), id, enabled);

        RegisteredClient client = lookupClient(row.clientId());
        if (client == null) {
            // 平台本体（IAM 自己）没有客户端，停用只落 iam_app.enabled。
            // 这**不影响**它能不能登录——它的会话不经过 OAuth 客户端
            log.info("应用 {} 没有 OAuth 客户端，停用只更新 iam_app 状态", row.appCode());
            return;
        }

        clients.save(rebuild(client, row.appType(), enabled));
        log.info("{}应用：id={} appCode={}", enabled ? "启用" : "停用", id, row.appCode());
    }

    /**
     * 停用状态的占位 grant type。
     *
     * <p>Spring 的 {@code RegisteredClient.Builder} 拒绝空 grant 集合
     * （{@code Assert.hasText}），所以不能真的清空。这个值不会匹配任何
     * 真实的授权请求——它的名字本身就是说明。
     */
    static final AuthorizationGrantType DISABLED_GRANT =
            new AuthorizationGrantType("urn:iam:disabled");

    /**
     * 重置密钥。
     *
     * @return 新的明文密钥。旧的立刻失效
     */
    @Transactional(rollbackFor = Exception.class)
    public String resetSecret(long id) {
        AppView row = get(id);
        RegisteredClient client = lookupClient(row.clientId());
        if (client == null) {
            throw new IamAdminException(row.clientId() == null
                    ? "「" + row.name() + "」不走 OAuth 客户端接入，没有密钥可重置"
                    : "客户端不存在，无法重置密钥：" + row.clientId());
        }
        String secret = generateSecret();
        clients.save(RegisteredClient.from(client)
                .clientSecret(encoder.encode(secret))
                .build());
        log.info("重置应用密钥：id={} appCode={}", id, row.appCode());
        return secret;
    }

    /**
     * 删除。
     *
     * <h2>只在从未签发过令牌时允许</h2>
     *
     * <p>已经签出去的令牌在 {@code oauth2_authorization} 里还挂着
     * {@code registered_client_id}。删了客户端会让内省查不到主体，
     * 表现是「用户突然全部 401」——而原因完全看不出来。
     *
     * <p>这不是保守，是**不可逆**：删除之后没有地方能查出"这个 id 曾经是什么"。
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(long id, String confirmCode) {
        AppView row = get(id);
        if (confirmCode == null || !confirmCode.equals(row.appCode())) {
            throw new IamAdminException("请输入应用编码 " + row.appCode() + " 以确认删除");
        }

        RegisteredClient client = lookupClient(row.clientId());
        if (client != null) {
            long issued = apps.countAuthorizations(client.getId());
            if (issued > 0) {
                throw new IamAdminException(
                        "该应用签发过 " + issued + " 次授权，不能删除。"
                                + "请改用「停用」——停用可恢复，删除不可逆");
            }
        }

        // 只删 iam_app，**不删 oauth2_registered_client**：
        // JdbcRegisteredClientRepository 没有 delete 方法，
        // 硬删要自己写 SQL 去动 Spring 的表——那是升级时会炸的东西。
        // 而且留着客户端不会造成问题：它没有对应的应用记录，就不在管理台里出现，
        // 但仍然能换令牌——所以删除前必须确认没签发过授权（上面已检查）。
        apps.deleteById(properties.getTenant(), id);
        log.info("删除应用：id={} appCode={}（客户端 {} 保留在协议层）",
                id, row.appCode(), row.clientId());
    }

    /**
     * 按类型重建客户端。
     *
     * <h2>为什么是"重建"而不是"改"</h2>
     *
     * <p>{@code RegisteredClient.from(client)} 之后调
     * {@code authorizationGrantType(...)} 是**追加**，不是替换——
     * 停用时加上 {@link #DISABLED_GRANT} 会得到「原有 grants + disabled」，
     * 令牌照样能换（测试抓到过）。要移除必须重建。
     *
     * <p>重建时保留：客户端主键 id、密钥、名称、回调地址、scope。
     * 这些是管理员已经配好的，停用/启用不该动它们。
     *
     * <p>{@code redirectUri} 必须带上：Spring 在
     * {@code build()} 时校验「有 authorization_code 就必须有回调地址」，
     * 漏了会抛 {@code redirectUris cannot be empty}。
     */
    private static RegisteredClient rebuild(RegisteredClient client, AppType type,
                                            boolean enabled) {
        RegisteredClient.Builder b = RegisteredClient.withId(client.getId())
                .clientId(client.getClientId())
                .clientSecret(client.getClientSecret())
                .clientName(client.getClientName())
                .clientAuthenticationMethods(m -> m.addAll(client.getClientAuthenticationMethods()))
                .scopes(s -> s.addAll(client.getScopes()))
                .redirectUris(u -> u.addAll(client.getRedirectUris()))
                .clientSettings(client.getClientSettings())
                .tokenSettings(client.getTokenSettings());

        if (enabled) {
            for (AuthorizationGrantType gt : type.grantTypes()) {
                b.authorizationGrantType(gt);
            }
        } else {
            b.authorizationGrantType(DISABLED_GRANT);
        }
        return b.build();
    }

    /**
     * 按 clientId 查客户端，**允许为空**。
     *
     * <p>平台本体（IAM 自己）不走 OAuth 客户端接入——它用会话登录，
     * 没有 client_id。直接 {@code findByClientId(null)} 在部分实现里会抛，
     * 所以统一走这里。
     */
    private RegisteredClient lookupClient(String clientId) {
        return clientId == null || clientId.isBlank() ? null : clients.findByClientId(clientId);
    }

    // ── 校验与工具 ──

    private String requireCode(String raw) {
        String code = require(raw, "应用编码不能为空");
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new IamAdminException(
                    "应用编码只能是 2–16 位小写字母、数字或下划线，且以字母开头：" + code);
        }
        if (RESERVED_CODES.contains(code)) {
            throw new IamAdminException("「" + code + "」是保留编码，请换一个");
        }
        return code;
    }

    private static AppType parseType(String raw) {
        try {
            return AppType.parse(raw);
        } catch (IllegalArgumentException e) {
            throw new IamAdminException(e.getMessage());
        }
    }

    private static String require(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IamAdminException(message);
        }
        return value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * 生成客户端密钥。
     *
     * <p>32 字节随机 → Base64url（43 字符）。用 {@link SecureRandom}，
     * 不用 {@code Math.random()}——后者是可预测的伪随机，
     * 拿来做密钥等于没有密钥。
     */
    private String generateSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 新建结果：明文密钥只在这里出现一次。 */
    public record Created(String appCode, String clientId, String clientSecret) {
    }

    /** 顶部四个数字。 */
    public record AppStats(long total, long enabled, long disabled, long owners) {
    }
}
