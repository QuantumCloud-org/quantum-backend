package com.alpha.security.crypto;

import com.alpha.framework.entity.Result;
import com.alpha.framework.enums.ResultCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.crypto.AEADBadTagException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AC4：加密请求的所有响应（含下游异常、过滤器写错误）都被加密且 AAD 绑定 nonce；白名单明文。 */
class E2eResponseTest {

    private final E2eFixture fx = new E2eFixture();

    @Test
    void jsonWrittenThroughTheWriterIsEncrypted() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);

        var response = send(request, (req, res) -> fx.jsonWriter.write((HttpServletResponse) res, 200, Result.ok("张三")));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentLength()).isEqualTo(response.getContentAsByteArray().length);
        assertThat(response.getContentAsString()).doesNotContain("张三").doesNotContain("\"code\"");
        assertThat(fx.decrypt(response, E2eFixture.nonceOf(request))).contains("\"code\":200").contains("\"data\":\"张三\"");
    }

    @Test
    void bytesWrittenThroughTheStreamIgnoreTheirPlaintextContentLength() throws Exception {
        var request = fx.encrypted("POST", "/system/user", null, "{}");
        byte[] json = "{\"code\":200}".getBytes(StandardCharsets.UTF_8);

        var response = send(request, (req, res) -> {
            res.setContentType("application/json");
            res.setContentLength(json.length);
            res.getOutputStream().write(json);
            res.flushBuffer();
        });

        assertThat(response.getContentLength()).isEqualTo(response.getContentAsByteArray().length).isNotEqualTo(json.length);
        assertThat(fx.decrypt(response, E2eFixture.nonceOf(request))).isEqualTo("{\"code\":200}");
    }

    @Test
    void responseIsBoundToTheRequestNonce() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);

        var response = send(request, (req, res) -> res.getWriter().write("{}"));

        assertThatThrownBy(() -> fx.decrypt(response, E2eTestClient.b64(E2eTestClient.random(16))))
                .isInstanceOf(AEADBadTagException.class);
    }

    @Test
    void errorWrittenByADownstreamFilterIsEncrypted() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);

        var response = send(request, (req, res) ->
                fx.jsonWriter.write((HttpServletResponse) res, 401, Result.fail(ResultCode.UNAUTHORIZED)));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(fx.decrypt(response, E2eFixture.nonceOf(request))).contains("\"code\":401");
    }

    @Test
    void uncaughtDownstreamExceptionBecomesAnEncryptedSystemError() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);

        var response = send(request, (req, res) -> {
            res.getWriter().write("{\"partial\":");
            throw new IllegalStateException("boom");
        });

        assertThat(response.getStatus()).isEqualTo(500);
        String plaintext = fx.decrypt(response, E2eFixture.nonceOf(request));
        assertThat(plaintext).contains("\"code\":" + ResultCode.SYSTEM_ERROR.getCode()).doesNotContain("partial").doesNotContain("boom");
    }

    @ParameterizedTest
    @CsvSource({"404, 404", "405, 405", "500, 500"})
    void sendErrorIsEncryptedInsteadOfFallingThroughToTheErrorPage(int status, int code) throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);

        var response = send(request, (req, res) -> ((HttpServletResponse) res).sendError(status, "internal detail"));

        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.isCommitted()).isFalse();
        String plaintext = fx.decrypt(response, E2eFixture.nonceOf(request));
        assertThat(plaintext).contains("\"code\":" + code).doesNotContain("internal detail");
    }

    @Test
    void oversizedResponseBecomesAnEncryptedSystemError() throws Exception {
        fx.properties.setMaxResponseBytes(1024);
        var request = fx.encrypted("GET", "/system/user/export-json", null, null);

        var response = send(request, (req, res) -> {
            res.getWriter().write("{\"secret\":\"" + "x".repeat(1024) + "\"}");
        });

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).doesNotContain("secret");
        String plaintext = fx.decrypt(response, E2eFixture.nonceOf(request));
        assertThat(plaintext).contains("\"code\":" + ResultCode.SYSTEM_ERROR.getCode()).doesNotContain("secret");
    }

    @Test
    void responseAtTheCapIsDelivered() throws Exception {
        fx.properties.setMaxResponseBytes(1024);
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        String body = "{\"a\":\"" + "x".repeat(1024 - 8) + "\"}";

        var response = send(request, (req, res) -> res.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8)));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(fx.decrypt(response, E2eFixture.nonceOf(request))).isEqualTo(body);
    }

    @Test
    void responseCapDefaultsToEightMegabytes() {
        assertThat(new E2eProperties().getMaxResponseBytes()).isEqualTo(8 * 1024 * 1024);
    }

    @Test
    void errorThrownDownstreamIsWrittenEncryptedBeforeItPropagates() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        var response = new MockHttpServletResponse();

        assertThatThrownBy(() -> fx.filter.doFilter(request, response, (req, res) -> {
            res.getWriter().write("{\"partial\":");
            throw new StackOverflowError("deep");
        })).isInstanceOf(StackOverflowError.class);

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.isCommitted()).isTrue();
        String plaintext = fx.decrypt(response, E2eFixture.nonceOf(request));
        assertThat(plaintext).contains("\"code\":" + ResultCode.SYSTEM_ERROR.getCode()).doesNotContain("partial").doesNotContain("deep");
    }

    @ParameterizedTest
    @ValueSource(ints = {302, 301, 307})
    void redirectIsEncryptedWithoutAPlaintextLocation(int status) throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        String location = "https://app.example.com/next?token=abc";

        var response = send(request, (req, res) -> {
            var http = (HttpServletResponse) res;
            if (status == 302) {
                http.sendRedirect(location);
            } else {
                http.sendRedirect(location, status);
            }
        });

        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getHeader("Location")).isNull();
        assertThat(response.getRedirectedUrl()).isNull();
        assertThat(response.getContentAsString()).doesNotContain("token=abc");
        assertThat(fx.decrypt(response, E2eFixture.nonceOf(request)))
                .contains("\"code\":" + status).contains("\"data\":\"" + location + "\"");
    }

    @Test
    void emptyBodyIsStillEncrypted() throws Exception {
        var request = fx.encrypted("POST", "/auth/logout", null, null);

        var response = send(request, (req, res) -> ((HttpServletResponse) res).setStatus(200));

        assertThat(fx.decrypt(response, E2eFixture.nonceOf(request))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"GET, 204", "GET, 304", "HEAD, 200"})
    void responsesWithoutABodyStayEmpty(String method, int status) throws Exception {
        var request = fx.encrypted(method, "/system/user/list", null, null);

        var response = send(request, (req, res) -> {
            ((HttpServletResponse) res).setStatus(status);
            res.getWriter().write("ignored");
        });

        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getHeader("X-E2E")).isEqualTo("1");
        assertThat(response.getContentAsByteArray()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/crypto/handshake", "/crypto/server-key",
            "/system/file/upload", "/system/file/upload/batch", "/system/file/download/12", "/system/file/preview/12",
            "/system/user/import", "/system/user/export",
            "/mcp", "/mcp/tools", "/oauth/token", "/.well-known/oauth-protected-resource",
            "/actuator/health", "/swagger-ui/index.html", "/v3/api-docs/swagger-config", "/doc.html",
            "/swagger-ui.html", "/webjars/swagger-ui/index.css", "/favicon.ico",
            "/error", "/auth/captcha"})
    void whitelistedPathsStayPlaintext(String path) throws Exception {
        var request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        var called = new AtomicBoolean();

        var response = send(request, (req, res) -> {
            called.set(true);
            res.getWriter().write("{\"plain\":true}");
        });

        assertThat(called).isTrue();
        assertThat(response.getHeader("X-E2E")).isNull();
        assertThat(response.getContentAsString()).isEqualTo("{\"plain\":true}");
    }

    @Test
    void whitelistIsMatchedWithoutTheContextPath() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/crypto/handshake");
        request.setContextPath("/api");
        request.setServletPath("/crypto/handshake");
        var called = new AtomicBoolean();

        send(request, (req, res) -> called.set(true));

        assertThat(called).isTrue();
    }

    /** 白名单按容器规范化后的 servletPath + pathInfo 匹配，与实际路由目标一致。 */
    @Test
    void whitelistIsMatchedOnTheNormalizedServletPath() throws Exception {
        var request = new MockHttpServletRequest("POST", "/%63rypto/handshake");
        request.setServletPath("/crypto/handshake");
        var called = new AtomicBoolean();

        send(request, (req, res) -> called.set(true));

        assertThat(called).isTrue();
    }

    @Test
    void rawUriOutsideTheWhitelistDoesNotLeakIntoIt() throws Exception {
        var request = new MockHttpServletRequest("GET", "/crypto/x");
        request.setServletPath("/system/user/list");
        var called = new AtomicBoolean();

        var response = send(request, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getContentAsString()).contains("\"code\":" + ResultCode.E2E_REQUIRED.getCode());
    }

    /** 非规范 URI 在白名单判断之前直接拒绝（不依赖 StrictHttpFirewall 的配置）。 */
    @ParameterizedTest
    @ValueSource(strings = {
            "/crypto/..;/system/user/list", "/crypto;x=1/handshake", "/crypto/%2e%2e/system/user/list",
            "/crypto/%2E%2E/system/user/list", "/crypto%2fhandshake", "/crypto%2F..%2Fsystem", "/crypto/%5c../system",
            "/crypto/%5C../system", "//crypto/handshake", "/crypto//handshake", "/crypto/./handshake",
            "/crypto/../system/user/list", "/crypto/.."})
    void nonNormalizedUriIsRejectedBeforeTheWhitelist(String uri) throws Exception {
        var request = new MockHttpServletRequest("GET", uri);
        request.setServletPath("/crypto/handshake");
        var called = new AtomicBoolean();

        var response = send(request, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getHeader("X-E2E")).isNull();
        assertThat(response.getContentAsString()).contains("\"code\":" + ResultCode.E2E_INVALID.getCode());
    }

    @Test
    void nonNormalizedUriIsRejectedEvenWhenEncrypted() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.setRequestURI("/crypto/..;/system/user/list");
        var called = new AtomicBoolean();

        var response = send(request, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getContentAsString()).contains("\"code\":" + ResultCode.E2E_INVALID.getCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/auth/login", "/auth/refresh", "/auth/logout", "/system/file/check", "/system/file/instant",
            "/system/file/list", "/system/file/uploads", "/system/user/importx", "/errors", "/", "/api/crypto/handshake",
            "/static/app.js", "/swagger-ui.htmlx", "/favicon.ico/x"})
    void everythingElseMustBeEncrypted(String path) throws Exception {
        var called = new AtomicBoolean();

        var request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);

        var response = send(request, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getContentAsString()).contains("\"code\":" + ResultCode.E2E_REQUIRED.getCode());
    }

    private MockHttpServletResponse send(MockHttpServletRequest request, FilterChain chain) throws Exception {
        var response = new MockHttpServletResponse();
        fx.filter.doFilter(request, response, chain);
        return response;
    }
}
