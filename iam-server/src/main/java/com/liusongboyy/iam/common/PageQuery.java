package com.liusongboyy.iam.common;

/**
 * 分页与关键字查询的公共规则。
 *
 * <h2>为什么集中在这里</h2>
 *
 * <p>页大小上限、越界回退、{@code % _ !} 转义这三件事，用户 / 角色 / 应用三处
 * 都要做。以前每处各写一份，改一处漏两处——而漏掉转义的表现是
 * 管理员搜 "100%" 时看到全部数据，很像"搜索坏了"。
 */
public final class PageQuery {

    /**
     * 单页最多取多少。
     *
     * <p>没有上限的话，一个 {@code ?size=100000} 就能把库拖死；
     * 前端的分页器与这里对齐。
     */
    public static final int MAX_PAGE_SIZE = 200;

    private PageQuery() {
    }

    /** 把请求的页大小夹进 [1, MAX_PAGE_SIZE]。 */
    public static int pageSize(int requested) {
        return Math.min(MAX_PAGE_SIZE, Math.max(1, requested));
    }

    /** 页码至少是 1。 */
    public static int requestedPage(int requested) {
        return Math.max(1, requested);
    }

    /**
     * 实际页码：越界时回退到最后一页，而不是返回空页。
     *
     * <p>删到只剩 3 页时停在第 5 页，空表格比"跳回最后一页"更像故障。
     * {@code total} 为 0 时保持请求的页码（调用方应直接返回空页）。
     */
    public static int actualPage(int requested, long total, int pageSize) {
        if (total <= 0) {
            return requested;
        }
        long lastPage = (total + pageSize - 1) / pageSize;
        return (int) Math.min(requested, lastPage);
    }

    /** 偏移量，配合 {@code LIMIT #{limit} OFFSET #{offset}}。 */
    public static long offset(int page, int pageSize) {
        return (long) (page - 1) * pageSize;
    }

    /**
     * 关键字模式：{@code %kw%}。
     *
     * <p>转义 {@code % _ !}：管理员搜 "100%" 时，它应该是字面量而不是通配。
     * 用 {@code !} 作转义符，避免在 Java 字符串里和反斜杠打架。
     * SQL 侧必须配 {@code ESCAPE '!'}。
     *
     * @return 空关键字返回 null（= 不加条件），而不是 {@code %%}
     */
    public static String likePattern(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String escaped = keyword.trim()
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }
}
