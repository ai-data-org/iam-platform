package com.liusongboyy.iam.common;

import java.util.List;

/**
 * 一页数据。
 *
 * <p>管理台的三个列表（用户 / 角色 / 应用）用同一个形状返回：
 * {@code items / total / page / size}。前端一份分页器就能驱动三个页面，
 * 而不是每页各自记住"总数存在哪个字段里"。
 *
 * @param total 服务端过滤后的总数，**不是本页条数**——分页器靠它算总页数
 * @param page  服务端纠正过的实际页码（越界时回到最后一页）
 * @param size  服务端实际使用的页大小（超上限时已夹到上限）
 */
public record PagedResult<T>(List<T> items, long total, int page, int size) {

    public PagedResult {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public static <T> PagedResult<T> empty(int page, int size) {
        return new PagedResult<>(List.of(), 0, page, size);
    }
}
