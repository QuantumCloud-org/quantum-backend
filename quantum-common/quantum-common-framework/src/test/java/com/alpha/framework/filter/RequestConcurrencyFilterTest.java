package com.alpha.framework.filter;

import com.alpha.framework.config.RequestConcurrencyProperties;
import com.alpha.framework.util.ServletJsonWriter;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestConcurrencyFilterTest {

    private final CountDownLatch holding = new CountDownLatch(1);

    private final CountDownLatch release = new CountDownLatch(1);

    @AfterEach
    void tearDown() {
        release.countDown();
    }

    @Test
    void requestBeyondThePermitsWaitsForAFreeSlot() throws Exception {
        var filter = filter(1, Duration.ofSeconds(5));
        holdTheOnlyPermit(filter);
        var entered = new AtomicBoolean();
        var response = new MockHttpServletResponse();

        Thread waiting = Thread.ofVirtual().start(() -> run(filter, "/system/user/list", response, (req, res) -> entered.set(true)));
        waiting.join(200);
        assertThat(entered).isFalse();
        assertThat(waiting.isAlive()).isTrue();

        release.countDown();
        waiting.join(5000);
        assertThat(entered).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void waitingPastTheTimeoutAnswers503WithTheErrorJson() throws Exception {
        var filter = filter(1, Duration.ofMillis(50));
        holdTheOnlyPermit(filter);
        var entered = new AtomicBoolean();
        var response = new MockHttpServletResponse();

        filter.doFilter(get("/system/user/list"), response, (req, res) -> entered.set(true));

        assertThat(entered).isFalse();
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString()).contains("\"code\":503", "\"message\":\"服务繁忙，请稍后重试\"");
    }

    @Test
    void permitIsReleasedWhenDownstreamThrows() throws Exception {
        var filter = filter(1, Duration.ofMillis(50));
        FilterChain failing = (req, res) -> {
            throw new IllegalStateException("boom");
        };

        assertThatThrownBy(() -> filter.doFilter(get("/system/user/list"), new MockHttpServletResponse(), failing))
                .hasMessage("boom");

        var response = new MockHttpServletResponse();
        var entered = new AtomicBoolean();
        filter.doFilter(get("/system/user/list"), response, (req, res) -> entered.set(true));
        assertThat(entered).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void healthChecksBypassTheGate() throws Exception {
        var filter = filter(1, Duration.ofMillis(50));
        holdTheOnlyPermit(filter);

        for (String path : new String[]{"/actuator/health", "/actuator/health/liveness"}) {
            var entered = new AtomicBoolean();
            var response = new MockHttpServletResponse();
            filter.doFilter(get(path), response, (req, res) -> entered.set(true));
            assertThat(entered).as(path).isTrue();
            assertThat(response.getStatus()).as(path).isEqualTo(200);
        }
    }

    private static RequestConcurrencyFilter filter(int max, Duration timeout) {
        var properties = new RequestConcurrencyProperties();
        properties.setMax(max);
        properties.setAcquireTimeout(timeout);
        return new RequestConcurrencyFilter(properties, new ServletJsonWriter(JsonMapper.builder().build()));
    }

    /** 占住唯一许可直到测试放行 */
    private void holdTheOnlyPermit(RequestConcurrencyFilter filter) throws InterruptedException {
        Thread.ofVirtual().start(() -> run(filter, "/system/slow", new MockHttpServletResponse(), (req, res) -> {
            holding.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(holding.await(5, TimeUnit.SECONDS)).isTrue();
    }

    private static void run(RequestConcurrencyFilter filter, String path, MockHttpServletResponse response, FilterChain chain) {
        try {
            filter.doFilter(get(path), response, chain);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static MockHttpServletRequest get(String path) {
        return new MockHttpServletRequest("GET", path);
    }
}
