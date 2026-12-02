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

    @Test
    void interruptWhileWaitingRestoresTheFlagAnswers503AndLeaksNoPermit() throws Exception {
        var filter = filter(1, Duration.ofSeconds(30));
        Thread holder = holdTheOnlyPermit(filter);
        var entered = new AtomicBoolean();
        var interruptedAfter = new AtomicBoolean();
        var response = new MockHttpServletResponse();

        Thread waiting = Thread.ofVirtual().start(() -> {
            run(filter, "/system/user/list", response, (req, res) -> entered.set(true));
            interruptedAfter.set(Thread.currentThread().isInterrupted());
        });
        awaitTimedWaiting(waiting);
        waiting.interrupt();
        waiting.join(5000);

        assertThat(waiting.isAlive()).isFalse();
        assertThat(entered).isFalse();
        assertThat(interruptedAfter).as("interrupt flag restored").isTrue();
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("\"code\":503", "\"message\":\"服务繁忙，请稍后重试\"");

        release.countDown();
        holder.join(5000);
        assertThat(holder.isAlive()).isFalse();

        // 许可数仍恰为 1：被中断的请求既没占走许可，也没多归还一个
        var holdingAgain = new CountDownLatch(1);
        var releaseAgain = new CountDownLatch(1);
        Thread secondHolder = holdOnePermit(filter, holdingAgain, releaseAgain);
        var next = new AtomicBoolean();
        var nextResponse = new MockHttpServletResponse();
        Thread queued = Thread.ofVirtual().start(() -> run(filter, "/system/user/list", nextResponse, (req, res) -> next.set(true)));
        awaitTimedWaiting(queued);
        assertThat(next).isFalse();

        releaseAgain.countDown();
        secondHolder.join(5000);
        queued.join(5000);
        assertThat(next).isTrue();
        assertThat(nextResponse.getStatus()).isEqualTo(200);
    }

    private static RequestConcurrencyFilter filter(int max, Duration timeout) {
        var properties = new RequestConcurrencyProperties();
        properties.setMax(max);
        properties.setAcquireTimeout(timeout);
        return new RequestConcurrencyFilter(properties, new ServletJsonWriter(JsonMapper.builder().build()));
    }

    /** 占住唯一许可直到测试放行 */
    private Thread holdTheOnlyPermit(RequestConcurrencyFilter filter) throws InterruptedException {
        return holdOnePermit(filter, holding, release);
    }

    /** 占住一个许可直到 release 放行；返回持有线程，join 后许可已归还 */
    private static Thread holdOnePermit(RequestConcurrencyFilter filter, CountDownLatch holding, CountDownLatch release)
            throws InterruptedException {
        Thread holder = Thread.ofVirtual().start(() -> run(filter, "/system/slow", new MockHttpServletResponse(), (req, res) -> {
            holding.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(holding.await(5, TimeUnit.SECONDS)).isTrue();
        return holder;
    }

    /** 等线程进入限时等待（即阻塞在 tryAcquire 上） */
    private static void awaitTimedWaiting(Thread thread) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (thread.getState() != Thread.State.TIMED_WAITING) {
            assertThat(System.nanoTime()).as("thread never blocked on the gate").isLessThan(deadline);
            Thread.sleep(5);
        }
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
