package com.liusongboyy.iam.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * IAM 客户端的 HTTP 超时。
 *
 * <h2>这个测试挡的是一个「安静地卡死」的失败</h2>
 *
 * <p>{@code RestClient.builder()} 的默认请求工厂没有连接与读取超时。
 * 实测踩到过：IAM 挂住时 ask 的 {@code EngineStartupCheck} 在启动阶段
 * 调角色目录，线程永久阻塞——{@code Started AskApplication} 打出来了，
 * 但 {@code /actuator/health} 一直是 {@code OUT_OF_SERVICE}，
 * 因为 {@code ApplicationRunner} 没跑完，readiness 就不会置为 UP。
 *
 * <p>不报错、不打日志、不超时，只是安静地卡着。所以必须有测试。
 */
class IamHttpTimeoutTest {

    @Test
    @DisplayName("★ 对端不响应时在读取超时内失败，而不是永久阻塞")
    void readTimeoutFires() throws Exception {
        // 一个只 accept、永不响应的 socket：模拟「IAM 挂起」
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<Socket> accepted = new AtomicReference<>();
            Thread acceptor = new Thread(() -> {
                try {
                    accepted.set(server.accept());
                } catch (IOException ignored) {
                    // 测试结束关闭 server 时会走到这里
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();

            RestClient client = IamHttp.withTimeouts(
                    RestClient.builder().baseUrl("http://127.0.0.1:" + server.getLocalPort()))
                    .build();

            long start = System.nanoTime();
            assertThatThrownBy(() -> client.get().uri("/iam/principal").retrieve().toBodilessEntity())
                    .as("不响应就该抛，而不是永远等下去")
                    .isInstanceOf(RuntimeException.class);
            Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

            assertThat(elapsed)
                    .as("应该在读取超时（%s）附近失败，实际 %s", IamHttp.READ_TIMEOUT, elapsed)
                    .isLessThan(IamHttp.READ_TIMEOUT.plusSeconds(3));

            Socket s = accepted.get();
            if (s != null) {
                s.close();
            }
        }
    }

    @Test
    @DisplayName("★ 连不上的地址在连接超时内失败")
    void connectTimeoutFires() {
        // 127.0.0.1:1 上没有服务，连接会被立刻拒绝（比超时更快）。
        // 这里验证的是"会失败"，不是"恰好等满 2 秒"——
        // 拒绝连接与超时都是可接受的快速失败
        RestClient client = IamHttp.withTimeouts(
                RestClient.builder().baseUrl("http://127.0.0.1:1")).build();

        long start = System.nanoTime();
        assertThatThrownBy(() -> client.get().uri("/x").retrieve().toBodilessEntity())
                .isInstanceOf(RuntimeException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .isLessThan(IamHttp.CONNECT_TIMEOUT.plusSeconds(3));
    }

    @Test
    @DisplayName("★ 不冲掉 MockRestServiceServer 的工厂（否则单测会真发请求）")
    void doesNotOverrideMockFactory() {
        // MockRestServiceServer.bindTo(builder) 会装它自己的工厂。
        // 如果 withTimeouts 无条件覆盖，mock 就失效了——
        // 症状是单测试图连真实地址然后失败，而报错完全指不到这里
        RestClient.Builder builder = RestClient.builder().baseUrl("http://iam.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        // 再套一次超时（模拟生产构造器的顺序）
        RestClient client = IamHttp.withTimeouts(builder).build();

        server.expect(requestTo("http://iam.test/iam/policy/roles"))
                .andRespond(withSuccess("{\"items\":[]}",
                        org.springframework.http.MediaType.APPLICATION_JSON));

        // 能走通说明 mock 还在
        assertThat(client.get().uri("/iam/policy/roles").retrieve().toBodilessEntity().getStatusCode().value())
                .isEqualTo(200);
        server.verify();
    }
}
