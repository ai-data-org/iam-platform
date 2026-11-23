package com.liusongboyy.iam.nav;

import java.util.List;

/**
 * 应用上报的完整导航。
 *
 * @param sections 分组列表。空表示"这个应用没有管理页"
 */
public record NavReport(List<Section> sections) {

    public NavReport {
        sections = sections == null ? List.of() : List.copyOf(sections);
    }

    /**
     * 上报的一个分组。
     *
     * <p>与 {@link NavSection} 的区别：这个<strong>没有 {@code appCode}</strong>——
     * 应用不该、也不需要知道自己在 IAM 里被登记成什么编码。
     * 那个值由 IAM 从请求路径里填。
     */
    public record Section(String label, List<NavItem> items) {
        public Section {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }
}
