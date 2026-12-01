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
        var called = new AtomicBoolean();

        send(request, (req, res) -> called.set(true));

        assertThat(called).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/auth/login", "/auth/refresh", "/auth/logout", "/system/file/check", "/system/file/instant",
            "/system/file/list", "/system/file/uploads", "/system/user/importx", "/errors", "/", "/api/crypto/handshake",
            "/static/app.js", "/swagger-ui.htmlx", "/favicon.ico/x"})
    void everythingElseMustBeEncrypted(String path) throws Exception {
        var called = new AtomicBoolean();

        var response = send(new MockHttpServletRequest("GET", path), (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getContentAsString()).contains("\"code\":" + ResultCode.E2E_REQUIRED.getCode());
    }

    private MockHttpServletResponse send(MockHttpServletRequest request, FilterChain chain) throws Exception {
        var response = new MockHttpServletResponse();
        fx.filter.doFilter(request, response, chain);
        return response;
    }
}
