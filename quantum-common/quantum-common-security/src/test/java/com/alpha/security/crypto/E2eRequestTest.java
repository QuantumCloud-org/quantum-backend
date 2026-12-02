package com.alpha.security.crypto;

import com.alpha.framework.enums.ResultCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** AC2：加密请求解密后下游拿到明文；篡改 ct / AAD（path、query、method）/ 设备不符 → 40010。 */
class E2eRequestTest {

    private final E2eFixture fx = new E2eFixture();
    private final AtomicReference<String> downstreamBody = new AtomicReference<>();
    private final AtomicReference<HttpServletRequest> downstreamRequest = new AtomicReference<>();
    private final FilterChain chain = (request, response) -> {
        downstreamRequest.set((HttpServletRequest) request);
        downstreamBody.set(new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
    };

    @Test
    void encryptedBodyReachesDownstreamAsPlaintextJson() throws Exception {
        String json = "{\"username\":\"alice\",\"nick\":\"张三\"}";
        var request = fx.encrypted("POST", "/system/user", null, json);

        fx.filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(downstreamBody.get()).isEqualTo(json);
        int plaintextLength = json.getBytes(StandardCharsets.UTF_8).length;
        assertThat(downstreamRequest.get().getContentLength()).isEqualTo(plaintextLength);
        assertThat(downstreamRequest.get().getContentLengthLong()).isEqualTo(plaintextLength);
        assertThat(downstreamRequest.get().getHeader("Content-Length")).isEqualTo(String.valueOf(plaintextLength));
        assertThat(downstreamRequest.get().getReader()).isNotNull();
    }

    @Test
    void bodylessRequestIsAuthenticatedByTheCtHeaderAndKeepsItsQuery() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", "pageNum=1&name=%E5%BC%A0", null);

        fx.filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(downstreamBody.get()).isEmpty();
        assertThat(downstreamRequest.get().getQueryString()).isEqualTo("pageNum=1&name=%E5%BC%A0");
    }

    @Test
    void aadUsesThePathWithoutTheContextPath() throws Exception {
        var request = fx.encrypted("DELETE", "/system/user/7", null, null);
        request.setContextPath("/api");
        request.setRequestURI("/api/system/user/7");

        fx.filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(downstreamRequest.get()).isNotNull();
    }

    @Test
    void tamperedBodyCiphertextIsRejected() throws Exception {
        var request = fx.encrypted("POST", "/system/user", null, "{\"a\":1}");
        String body = new String(request.getContentAsByteArray(), StandardCharsets.UTF_8);
        String ct = body.substring(7, body.length() - 2);
        byte[] raw = Base64.getDecoder().decode(ct);
        raw[0] ^= 0x01;
        request.setContent(("{\"ct\":\"" + Base64.getEncoder().encodeToString(raw) + "\"}").getBytes(StandardCharsets.UTF_8));

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @Test
    void tamperedHeaderCiphertextIsRejected() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        byte[] raw = Base64.getDecoder().decode(request.getHeader("X-E2E-Ct"));
        raw[raw.length - 1] ^= 0x01;
        request.removeHeader("X-E2E-Ct");
        request.addHeader("X-E2E-Ct", Base64.getEncoder().encodeToString(raw));

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @Test
    void changedPathIsRejected() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.setRequestURI("/system/role/list");

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @Test
    void changedQueryIsRejected() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", "pageNum=1", null);
        request.setQueryString("pageNum=2");

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @Test
    void addedQueryIsRejected() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.setQueryString("pageNum=2");

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @Test
    void changedMethodIsRejected() throws Exception {
        var request = fx.encrypted("GET", "/system/user/7", null, null);
        request.setMethod("DELETE");

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"device-2", ""})
    void otherDeviceIsRejected(String device) throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.removeHeader("X-Device-Id");
        if (!device.isEmpty()) {
            request.addHeader("X-Device-Id", device);
        }

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @Test
    void plaintextThatIsNotJsonIsRejected() throws Exception {
        assertRejected(fx.encrypted("POST", "/system/user", null, "<xml/>"), ResultCode.E2E_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"ct\":\"AAAA\",\"v\":1}", "{\"data\":\"x\"}", "[]", "not json"})
    void bodyOtherThanACtEnvelopeIsRejected(String body) throws Exception {
        var request = fx.encrypted("POST", "/system/user", null, "{}");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @Test
    void encryptedBodyMustBeSentAsJson() throws Exception {
        var request = fx.encrypted("POST", "/system/user", null, "{}");
        request.setContentType("text/plain");

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"X-E2E-Ts", "X-E2E-Nonce", "X-E2E-Iv", "X-E2E-Ct"})
    void missingProtocolHeaderIsRejected(String header) throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.removeHeader(header);

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"X-E2E-Iv:short", "X-E2E-Iv:not-base64", "X-E2E-Nonce:short", "X-E2E-Nonce:unpadded"})
    void malformedNonceOrIvIsRejected(String spec) throws Exception {
        String header = spec.substring(0, spec.indexOf(':'));
        String kind = spec.substring(spec.indexOf(':') + 1);
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        String original = request.getHeader(header);
        request.removeHeader(header);
        request.addHeader(header, switch (kind) {
            case "short" -> "AAAA";
            case "not-base64" -> "%%%%%%%%%%%%%%%%";
            default -> original.replace("=", "");
        });

        assertRejected(request, ResultCode.E2E_INVALID);
    }

    @Test
    void oversizedCiphertextIsRejectedBeforeDecryption() throws Exception {
        var request = fx.encrypted("POST", "/system/user", null, "{}");
        request.setContent(new byte[3 * 1024 * 1024 + 1]);
        var response = new MockHttpServletResponse();

        fx.filter.doFilter(request, response, chain);

        assertThat(downstreamRequest.get()).isNull();
        assertThat(response.getStatus()).isEqualTo(ResultCode.CONTENT_TOO_LARGE.getCode());
    }

    @Test
    void ciphertextLimitFollowsTheJsonBodyLimit() throws Exception {
        var properties = new com.alpha.security.config.SecurityProperties();
        properties.setMaxJsonBody(org.springframework.util.unit.DataSize.ofKilobytes(1));
        var small = new E2eFixture(properties);
        var request = small.encrypted("POST", "/system/user", null, "{\"notes\":\"" + "a".repeat(4096) + "\"}");
        var response = new MockHttpServletResponse();

        small.filter.doFilter(request, response, chain);

        assertThat(downstreamRequest.get()).isNull();
        assertThat(response.getStatus()).isEqualTo(ResultCode.CONTENT_TOO_LARGE.getCode());
    }

    @Test
    void ciphertextOfAPlaintextAtTheJsonBodyLimitIsAccepted() throws Exception {
        String json = "{\"notes\":\"" + "a".repeat(2 * 1024 * 1024 - 12) + "\"}";
        var request = fx.encrypted("POST", "/system/user", null, json);

        fx.filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(downstreamBody.get()).isEqualTo(json);
    }

    private void assertRejected(MockHttpServletRequest request, ResultCode code) throws Exception {
        var response = new MockHttpServletResponse();

        fx.filter.doFilter(request, response, chain);

        assertThat(downstreamRequest.get()).isNull();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getHeader("X-E2E")).isNull();
        assertThat(response.getContentAsString()).contains("\"code\":" + code.getCode());
    }
}
