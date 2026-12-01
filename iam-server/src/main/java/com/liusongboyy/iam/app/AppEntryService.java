package com.liusongboyy.iam.app;

import com.liusongboyy.iam.config.IamProperties;
import com.liusongboyy.iam.permission.EffectivePermissionResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 「这个用户能进入哪些应用」。
 *
 * <h2>为什么需要它</h2>
 *
 * <p>IAM 从问数拆出来之后顶栏还挂着一个写死的「去问数」。那是拆分期的
 * 遗留，而且带来两个实打实的失败：
 *
 * <ul>
 *   <li>接入别的应用（数据质量…）之后，用户在 IAM 里**没有入口**——
 *       只能自己记住 {@code /app/xxx} 这个地址</li>
 *   <li>没有接入问数的部署上，「去问数」永远 404——平台自带一个坏链接</li>
 * </ul>
 *
 * <p>入口本来就该是**应用的属性**（{@code iam_app.entry_url}），这里把它
 * 和"用户能不能进"合起来回答。判据不是"你是不是管理员"——
 * 普通用户也能从 IAM 进应用，只是进不去管理页。
 *
 * <h2>可见性判据</h2>
 *
 * <ol>
 *   <li>应用启用且有入口地址（服务间客户端、渠道这类没有页面，自然不出现）</li>
 *   <li>平台本体（{@code iam}）不列：用户已经在里面了，列出来是"从这里进这里"</li>
 *   <li>用户没有任何该应用的权限码时**仍然列出**——权限码管的是"能不能用
 *       某个功能"，而"能不能登录进这个应用"是应用自己的事。IAM 替它做
 *       准入判断等于替它做了一部分授权决策</li>
 * </ol>
 *
 * <p>第三条值得展开：如果这里过滤掉"没有权限码的应用"，那么一个刚建好、
 * 还没配权限码的应用对所有人都不出现——包括正准备去它那里配第一个页面的
 * 管理员。那会让新应用"接了但进不去"。宁可多列一个，让应用自己拒绝。
 */
@Service
public class AppEntryService {

    private static final Logger log = LoggerFactory.getLogger(AppEntryService.class);

    private final AppMapper apps;
    private final IamProperties properties;

    public AppEntryService(AppMapper apps, IamProperties properties) {
        this.apps = apps;
        this.properties = properties;
    }

    /**
     * 可进入的应用清单（不含平台本体）。
     *
     * <p>顺序：有入口的在前，按 id。内置客户端（没有 {@code iam_app} 记录）
     * 天然不在其中——它们不是给人点进去的页面。
     */
    public List<AppEntry> entries() {
        List<AppEntry> out = new ArrayList<>();
        for (AppRow app : apps.selectAll(properties.getTenant())) {
            if (!app.enabled()) {
                continue;
            }
            if ("iam".equals(app.appCode())) {
                continue;
            }
            String url = app.entryUrl();
            if (url == null || url.isBlank()) {
                continue;
            }
            out.add(new AppEntry(app.appCode(), app.name(), url.trim(), app.description()));
        }
        return List.copyOf(out);
    }

    /**
     * 一个可进入的应用。
     *
     * @param appCode     应用编码。前端可用它关联该应用的品牌色/图标
     * @param name        显示名
     * @param entryUrl    站内路径（如 {@code /app/ask}）。已在写入时校验过以 / 开头
     * @param description 一句话说明，可为空
     */
    public record AppEntry(String appCode, String name, String entryUrl, String description) {
    }
}
