package com.liusongboyy.iam.nav;

import java.util.List;

/**
 * 导航分组：一个应用一组。
 *
 * @param appCode 所属应用。IAM 自己的分组用 {@code iam}
 * @param label   分组标题，如「平台」「问数」
 */
public record NavSection(String appCode, String label, List<NavItem> items) {
    public NavSection {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
