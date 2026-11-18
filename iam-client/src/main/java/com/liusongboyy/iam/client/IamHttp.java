package com.liusongboyy.iam.client;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * IAM 客户端的 HTTP 装配。
 *
 * <h2>为什么必须显式设超时</h2>
 *
 * <p>{@code RestClient.builder()} 的默认请求工厂是 JDK {@code HttpClient}，
 * <b>连接与读取都没有超时</b>——一个不响应的对端会让调用线程永久阻塞。
 *
 * <p>实测踩到过：IAM 挂住时，ask 的 {@code EngineStartupCheck} 在启动阶段
 * 调角色目录，线程永久卡住。表现是 {@code Started AskApplication} 打出来了，
 * 但 {@code /actuator/health} 一直是 {@code OUT_OF_SERVICE}——因为
 * {@code ApplicationRunner} 没跑完，readiness 就不会置为 UP。
 * 而 k8s 看到的就是「进程活着但永远不就绪」。
 *
 * <p>这个失败模式很坏：它不报错、不打日志、不超时，只是安静地卡着。
 * 所以超时不是"优化"，是**必须有**。
 *
 * <h2>两个值为什么不一样</h2>
 *
 * <ul>
 *   <li><b>连接超时 2 秒</b>：同机房或同 VPC 内连不上，就是连不上——
 *       等更久没有意义</li>
 *   <li><b>读取超时 5 秒</b>：IAM 要查库拼主体（组织、角色、权限），
 *       比一次 ping 重。但也不能给太多——调用方可能是在启动路径上</li>
 * </ul>
 *
 * <p>两个值都远小于「用户能忍多久」。宁可快速失败让上层降级，
 * 也不要让一个请求把线程池占满。
 */
final class IamHttp {

    /** 连接超时。 */
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);

    /**
     * 读取超时。
     *
     * <p>比连接超时宽，因为 IAM 的 {@code /iam/principal} 要现查组织与权限。
     */
    static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private IamHttp() {
    }

    /**
     * 带超时的请求工厂。
     *
     * <p>用 {@link SimpleClientHttpRequestFactory} 而不是 JDK HttpClient：
     * 它直接暴露 {@code setConnectTimeout}/{@code setReadTimeout}，
     * 不需要绕 {@code HttpClient.Builder}。
     */
    static SimpleClientHttpRequestFactory requestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(READ_TIMEOUT);
        return factory;
    }

    /**
     * 给 Builder 套上超时。
     *
     * <h2>为什么不能无条件覆盖</h2>
     *
     * <p>测试用 {@code MockRestServiceServer.bindTo(builder)} 时，它会把
     * 自己的请求工厂装到 builder 上。这里再无条件 {@code requestFactory(...)}
     * 就会把 mock 冲掉——测试变成真发请求，报错是
     * {@code I/O error on GET request for "http://iam.test"}，
     * 完全指不到"工厂被覆盖了"这个真实原因。实测踩到过。
     *
     * <p>所以先探测 builder 上有没有工厂。{@code RestClient.Builder} 没有
     * 公开的 getter，只能反射读 {@code requestFactory} 字段——这不是优雅，
     * 但它把"测试被静默破坏"变成了"不会发生"。
     *
     * <p>读不到字段时**不设**超时而不是盲设：宁可某个版本少一层超时保护，
     * 也不要让所有单测悄悄变成真发请求。
     */
    static RestClient.Builder withTimeouts(RestClient.Builder builder) {
        if (hasRequestFactory(builder)) {
            return builder;
        }
        return builder.requestFactory(requestFactory());
    }

    /**
     * builder 上是否已经装了请求工厂。
     *
     * <p>Spring 的 {@code DefaultRestClientBuilder} 内部字段名是
     * {@code requestFactory}。字段不存在或不可读时返回 {@code true}
     * （当作"已有"，即不覆盖）——见 {@link #withTimeouts} 的说明。
     */
    private static boolean hasRequestFactory(RestClient.Builder builder) {
        try {
            java.lang.reflect.Field f = builder.getClass().getDeclaredField("requestFactory");
            f.setAccessible(true);
            return f.get(builder) != null;
        } catch (NoSuchFieldException | IllegalAccessException | RuntimeException e) {
            return true;
        }
    }
}
