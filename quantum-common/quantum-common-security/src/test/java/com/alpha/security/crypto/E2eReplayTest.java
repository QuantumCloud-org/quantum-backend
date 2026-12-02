package com.alpha.security.crypto;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.framework.enums.ResultCode;
import jakarta.servlet.FilterChain;
import com.alpha.cache.util.CacheClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static com.alpha.security.crypto.E2eTestClient.b64;
import static com.alpha.security.crypto.E2eTestClient.random;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** AC3：重放 → 40013；ts 超窗 → 40010；kid 过期 → 40011；未加密非白名单 → 40012。 */
class E2eReplayTest {

    private final E2eFixture fx = new E2eFixture();
    private final AtomicInteger downstreamCalls = new AtomicInteger();
    private final FilterChain chain = (request, response) -> downstreamCalls.incrementAndGet();

    @Test
    void sameNonceIsAcceptedOnceThenRejectedAsReplay() throws Exception {
        long ts = System.currentTimeMillis();
        String nonce = b64(random(16));

        var first = send(fx.encrypted("POST", "/system/user", null, "{\"a\":1}", ts, nonce));
        var replay = send(fx.encrypted("POST", "/system/user", null, "{\"a\":1}", ts, nonce));

        assertThat(first.getStatus()).isEqualTo(200);
        assertRejected(replay, ResultCode.E2E_REPLAY);
        assertThat(downstreamCalls).hasValue(1);
    }

    @Test
    void nonceIsOnlyConsumedByAnAuthenticRequest() throws Exception {
        long ts = System.currentTimeMillis();
        String nonce = b64(random(16));
        var forged = fx.encrypted("GET", "/system/user/list", null, null, ts, nonce);
        forged.setRequestURI("/system/role/list");

        assertRejected(send(forged), ResultCode.E2E_INVALID);
        assertThat(send(fx.encrypted("GET", "/system/user/list", null, null, ts, nonce)).getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(longs = {-61_000, 61_000, -3_600_000})
    void timestampOutsideTheSixtySecondWindowIsRejected(long offset) throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null, System.currentTimeMillis() + offset, b64(random(16)));

        assertRejected(send(request), ResultCode.E2E_INVALID);
    }

    @ParameterizedTest
    @ValueSource(longs = {-55_000, 55_000})
    void timestampInsideTheWindowIsAccepted(long offset) throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null, System.currentTimeMillis() + offset, b64(random(16)));

        assertThat(send(request).getStatus()).isEqualTo(200);
    }

    @Test
    void configuredClockSkewNarrowsTheWindow() throws Exception {
        var properties = new E2eProperties();
        properties.setClockSkew(Duration.ofSeconds(10));
        var narrow = new E2eFixture(properties);
        var response = new MockHttpServletResponse();

        narrow.filter.doFilter(narrow.encrypted("GET", "/system/user/list", null, null,
                System.currentTimeMillis() - 30_000, b64(random(16))), response, chain);

        assertThat(response.getContentAsString()).contains("\"code\":" + ResultCode.E2E_INVALID.getCode());
        assertThat(downstreamCalls).hasValue(0);
    }

    /** 偏差 ±skew 意味着同一 nonce 可在 2×skew 的跨度内到达，保留期须覆盖它并留余量 */
    @Test
    void nonceOutlivesTheWholeSkewWindowWithAMargin() {
        assertThat(nonceTtl(new E2eProperties())).isEqualTo(Duration.ofSeconds(180));

        var properties = new E2eProperties();
        properties.setClockSkew(Duration.ofSeconds(90));
        assertThat(nonceTtl(properties)).isEqualTo(Duration.ofSeconds(240));
    }

    private static Duration nonceTtl(E2eProperties properties) {
        var cache = mock(CacheClient.class);
        new E2eCryptoService(cache, properties, new MockEnvironment()).registerNonce("kid", "nonce");
        var ttl = ArgumentCaptor.forClass(Duration.class);
        verify(cache).setIfAbsent(anyString(), eq("1"), ttl.capture());
        return ttl.getValue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "", "-1", "1.5e12"})
    void malformedTimestampIsRejected(String ts) throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.removeHeader("X-E2E-Ts");
        request.addHeader("X-E2E-Ts", ts);

        assertRejected(send(request), ResultCode.E2E_INVALID);
    }

    /** local 缓存模式下，大量 nonce 塞满通用缓存也不能把未过期的 nonce 挤掉（否则可重放）。 */
    @Test
    void nonceIsNotEvictedByCapacityPressure() {
        for (int i = 0; i < 60_000; i++) {
            fx.service.registerNonce(fx.kid, "flood-" + i);
        }
        String nonce = b64(random(16));
        assertThat(fx.service.registerNonce(fx.kid, nonce)).isTrue();
        for (int i = 60_000; i < 120_000; i++) {
            fx.service.registerNonce(fx.kid, "flood-" + i);
        }

        assertThat(fx.service.registerNonce(fx.kid, nonce)).isFalse();
        assertThat(fx.service.registerNonce(fx.kid, "flood-0")).isFalse();
    }

    @Test
    void expiredKidAsksTheClientToHandshakeAgain() throws Exception {
        fx.cache.delete(CacheKeyConstant.CRYPTO_SESSION + fx.kid);

        assertRejected(send(fx.encrypted("GET", "/system/user/list", null, null)), ResultCode.E2E_KEY_EXPIRED);
    }

    @Test
    void malformedKidIsInvalidRatherThanExpired() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.removeHeader("X-E2E-Kid");
        request.addHeader("X-E2E-Kid", "not a kid");

        assertRejected(send(request), ResultCode.E2E_INVALID);
    }

    @Test
    void successfulRequestSlidesTheSessionTtl() throws Exception {
        String key = CacheKeyConstant.CRYPTO_SESSION + fx.kid;
        fx.cache.expire(key, Duration.ofSeconds(5));

        send(fx.encrypted("GET", "/system/user/list", null, null));

        assertThat(fx.cache.getExpire(key)).isGreaterThan(Duration.ofMinutes(29).toSeconds());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS"})
    void unencryptedRequestToAProtectedPathIsRequiredToEncrypt(String method) throws Exception {
        var request = new MockHttpServletRequest(method, "/auth/login");
        request.setContentType("application/json");
        request.setContent("{\"username\":\"alice\"}".getBytes());

        assertRejected(send(request), ResultCode.E2E_REQUIRED);
    }

    private MockHttpServletResponse send(MockHttpServletRequest request) throws Exception {
        var response = new MockHttpServletResponse();
        fx.filter.doFilter(request, response, chain);
        return response;
    }

    private static void assertRejected(MockHttpServletResponse response, ResultCode code) throws Exception {
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getHeader("X-E2E")).isNull();
        assertThat(response.getContentAsString()).contains("\"code\":" + code.getCode());
    }
}
