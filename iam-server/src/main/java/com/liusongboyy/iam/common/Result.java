package com.liusongboyy.iam.common;

import java.io.Serializable;

/**
 * 统一响应体。
 *
 * <h2>为什么是 IAM 自己的一份，而不是依赖公共模块</h2>
 *
 * <p>它原来是 {@code com.liusongboyy.iam.common.Result}——
 * 问数项目的公共模块。IAM 独立成平台之后，为一个 30 行的 DTO 把整个问数的
 * 公共件拉进来，等于让 IAM 的构建跟着另一个项目走，那正是拆分要消除的东西。
 *
 * <p>两份实现会不会漂移？**会，但无所谓**——它是个线上协议，改它就得改所有
 * 调用方，那时两边都必然要动。真正危险的是「共享一个内部类型」：那种漂移
 * 表现为「问数升级了公共件，IAM 编译失败」，而两者本该毫无关系。
 *
 * <h2>字段形状不能随便改</h2>
 *
 * <p>{@code code / message / data} 三个字段是前端与网关的既有契约
 * （前端读 {@code res.code === 200}）。改字段名等于同时改所有客户端。
 */
public class Result<T> implements Serializable {

    private Integer code;
    private String message;
    private T data;

    private Result() {
    }

    public static <T> Result<T> success(T data) {
        Result<T> result = new Result<>();
        result.code = 200;
        result.message = "success";
        result.data = data;
        return result;
    }

    public static <T> Result<T> success() {
        return success(null);
    }

    public static <T> Result<T> error(Integer code, String message) {
        Result<T> result = new Result<>();
        result.code = code;
        result.message = message;
        return result;
    }

    public static <T> Result<T> error(String message) {
        return error(500, message);
    }

    public Integer getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public T getData() {
        return data;
    }
}
