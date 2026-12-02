package com.alpha.security.crypto;

import com.alpha.framework.entity.Result;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import com.alpha.framework.util.ServletJsonWriter;
import com.alpha.security.config.SecurityProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.InvalidMimeTypeException;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * 应用层端到端加密过滤器（线协议 v1）
 * <p>
 * 仅在 Security 过滤链内执行（CorsFilter 之后、TokenAuthenticationFilter 之前）：校验并解密请求，
 * 下游拿到的都是明文；其后所有写出（含认证/鉴权处理器、限流、全局异常处理）都经响应包装统一加密。
 * 白名单（二进制上传下载、导入导出、MCP/OAuth、文档、探活、握手本身）不加密不校验，其余路径默认要求加密。
 */
@Slf4j
public class E2eCryptoFilter extends OncePerRequestFilter {

    static final String HEADER_KID = "X-E2E-Kid";
    static final String HEADER_TS = "X-E2E-Ts";
    static final String HEADER_NONCE = "X-E2E-Nonce";
    static final String HEADER_IV = "X-E2E-Iv";
    static final String HEADER_CT = "X-E2E-Ct";
    public static final String RESPONSE_HEADER = "X-E2E";

    /** AES-GCM 认证标签长度 */
    private static final int GCM_TAG_BYTES = 16;

    /** 密文信封 {"ct":"…"} 及空白的余量 */
    private static final int ENVELOPE_MARGIN_BYTES = 1024;

    /** 按容器规范化后的 servletPath + pathInfo 匹配（即实际路由目标）；非规范的原始 URI 在匹配之前已被拒绝 */
    static final List<String> PLAINTEXT_PATHS = List.of(
            "/crypto/**",
            "/system/file/upload",
            "/system/file/upload/batch",
            "/system/file/download/**",
            "/system/file/preview/**",
            "/system/user/import",
            "/system/user/export",
            "/mcp/**",
            "/oauth/**",
            "/.well-known/**",
            "/actuator/**",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/doc.html",
            "/swagger-ui.html",
            "/webjars/**",
            "/favicon.ico",
            "/error",
            "/auth/captcha");

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final E2eCryptoService cryptoService;
    private final E2eProperties properties;
    private final SecurityProperties securityProperties;
    private final ServletJsonWriter jsonWriter;
    private final ObjectMapper mapper;

    public E2eCryptoFilter(E2eCryptoService cryptoService, E2eProperties properties, SecurityProperties securityProperties,
                           ServletJsonWriter jsonWriter, ObjectMapper mapper) {
        this.cryptoService = cryptoService;
        this.properties = properties;
        this.securityProperties = securityProperties;
        this.jsonWriter = jsonWriter;
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        if (isNonNormalized(request.getRequestURI())) {
            reject(request, response, HttpServletResponse.SC_BAD_REQUEST, ResultCode.E2E_INVALID.getCode(), ResultCode.E2E_INVALID.getMessage());
            return;
        }
        if (request.getHeader(HEADER_KID) == null) {
            reject(request, response, HttpServletResponse.SC_BAD_REQUEST, ResultCode.E2E_REQUIRED.getCode(), ResultCode.E2E_REQUIRED.getMessage());
            return;
        }
        Verified verified;
        try {
            verified = verify(request);
        } catch (BizException e) {
            reject(request, response, HttpServletResponse.SC_BAD_REQUEST, e.getCode(), e.getMessage());
            return;
        } catch (CiphertextTooLargeException e) {
            reject(request, response, ResultCode.CONTENT_TOO_LARGE.getCode(), ResultCode.CONTENT_TOO_LARGE.getCode(), ResultCode.CONTENT_TOO_LARGE.getMessage());
            return;
        }
        E2eResponseWrapper wrapped = new E2eResponseWrapper(response, jsonWriter, properties.getMaxResponseBytes());
        try {
            filterChain.doFilter(verified.request(), wrapped);
        } catch (IOException | ServletException | RuntimeException e) {
            // 不交给容器错误页（/error 会明文写出），改写为加密的系统错误
            log.error("【E2E】加密请求处理异常 | {} {}", request.getMethod(), request.getRequestURI(), e);
            wrapped.failWithSystemError();
        } catch (Error e) {
            // Error 仍交给容器，但先写出并提交加密的系统错误，容器无法再明文写出错误页
            log.error("【E2E】加密请求处理错误 | {} {}", request.getMethod(), request.getRequestURI(), e);
            wrapped.failWithSystemError();
            writeEncrypted(request, response, wrapped, verified);
            response.flushBuffer();
            throw e;
        }
        if (wrapped.overflowed()) {
            log.error("【E2E】响应超过加密缓冲上限 {} 字节 | {} {}", properties.getMaxResponseBytes(), request.getMethod(), request.getRequestURI());
            wrapped.failWithSystemError();
        }
        writeEncrypted(request, response, wrapped, verified);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.isEnabled()) {
            return true;
        }
        if (isNonNormalized(request.getRequestURI())) {
            return false;
        }
        String path = normalizedPath(request);
        return PLAINTEXT_PATHS.stream().anyMatch(pattern -> PATH_MATCHER.match(pattern, path));
    }

    /**
     * 原始 URI 含路径参数、编码分隔符/点、空段或点段时，容器的路由目标可能与原始 URI 不同（如 /crypto/..;/system/user/list），
     * 一律拒绝，不依赖 StrictHttpFirewall 的配置。
     */
    static boolean isNonNormalized(String uri) {
        String lower = uri.toLowerCase(Locale.ROOT);
        return lower.contains(";") || lower.contains("%2f") || lower.contains("%5c") || lower.contains("%2e")
                || lower.contains("//") || lower.contains("/./") || lower.contains("/../") || lower.endsWith("/..");
    }

    private static String normalizedPath(HttpServletRequest request) {
        String pathInfo = request.getPathInfo();
        return pathInfo == null ? request.getServletPath() : request.getServletPath() + pathInfo;
    }

    private void writeEncrypted(HttpServletRequest request, HttpServletResponse response, E2eResponseWrapper wrapped, Verified verified) throws IOException {
        response.setHeader(RESPONSE_HEADER, "1");
        int status = response.getStatus();
        if (HttpMethod.HEAD.matches(request.getMethod()) || status < 200
                || status == HttpServletResponse.SC_NO_CONTENT || status == HttpServletResponse.SC_NOT_MODIFIED) {
            return;
        }
        byte[] body = cryptoService.sealResponse(verified.key(), verified.nonce(), wrapped.plaintext());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
    }

    private Verified verify(HttpServletRequest request) throws IOException {
        String kid = request.getHeader(HEADER_KID);
        String ts = request.getHeader(HEADER_TS);
        String nonce = request.getHeader(HEADER_NONCE);
        String iv = request.getHeader(HEADER_IV);
        if (ts == null || !ts.matches("\\d{1,15}")) {
            throw E2eCryptoService.invalid();
        }
        E2eCryptoService.decodeCanonical(nonce, E2eCryptoService.NONCE_BYTES);
        byte[] ivBytes = E2eCryptoService.decodeCanonical(iv, E2eCryptoService.IV_BYTES);

        E2eSession session = cryptoService.findSession(kid);
        if (session == null) {
            throw new BizException(ResultCode.E2E_KEY_EXPIRED);
        }
        if (!session.deviceId().equals(request.getHeader(CryptoController.HEADER_DEVICE_ID))) {
            throw E2eCryptoService.invalid();
        }
        if (Math.abs(System.currentTimeMillis() - Long.parseLong(ts)) > properties.getClockSkew().toMillis()) {
            throw E2eCryptoService.invalid();
        }

        byte[] aad = aad(request, ts, nonce, kid);
        byte[] body = readBody(request);
        byte[] plaintext;
        if (body.length == 0) {
            plaintext = open(session.key(), ivBytes, ciphertextFromHeader(request), aad);
            if (plaintext.length != 0) {
                throw E2eCryptoService.invalid();
            }
        } else {
            plaintext = open(session.key(), ivBytes, ciphertextFromBody(request, body), aad);
            requireJson(plaintext);
        }
        // 只有通过 GCM 认证的请求才登记 nonce，伪造请求无法预占他人的 nonce
        if (!cryptoService.registerNonce(kid, nonce)) {
            throw new BizException(ResultCode.E2E_REPLAY);
        }
        cryptoService.touch(kid);
        return new Verified(new E2eRequestWrapper(request, plaintext), session.key(), nonce);
    }

    /** AAD = METHOD \n pathWithQuery \n ts \n nonce \n kid；path 去掉 context-path，保持原始（未解码）URI 与 query。 */
    static byte[] aad(HttpServletRequest request, String ts, String nonce, String kid) {
        String query = request.getQueryString();
        String pathWithQuery = query == null || query.isEmpty() ? path(request) : path(request) + "?" + query;
        return (request.getMethod() + "\n" + pathWithQuery + "\n" + ts + "\n" + nonce + "\n" + kid).getBytes(StandardCharsets.UTF_8);
    }

    static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    private static byte[] ciphertextFromHeader(HttpServletRequest request) {
        String ct = request.getHeader(HEADER_CT);
        if (ct == null || ct.isEmpty()) {
            throw E2eCryptoService.invalid();
        }
        return decodeBase64(ct);
    }

    private byte[] ciphertextFromBody(HttpServletRequest request, byte[] body) {
        if (!isJson(request.getContentType())) {
            throw E2eCryptoService.invalid();
        }
        JsonNode envelope;
        try {
            envelope = mapper.readTree(body);
        } catch (JacksonException e) {
            throw E2eCryptoService.invalid();
        }
        JsonNode ct = envelope.get("ct");
        if (!envelope.isObject() || envelope.size() != 1 || ct == null || !ct.isString()) {
            throw E2eCryptoService.invalid();
        }
        return decodeBase64(ct.asString());
    }

    private void requireJson(byte[] plaintext) {
        try {
            JsonNode node = mapper.readTree(plaintext);
            if (node == null || node.isMissingNode()) {
                throw E2eCryptoService.invalid();
            }
        } catch (JacksonException e) {
            throw E2eCryptoService.invalid();
        }
    }

    private static byte[] open(byte[] key, byte[] iv, byte[] ciphertext, byte[] aad) {
        try {
            return E2eCrypto.open(key, iv, ciphertext, aad);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw E2eCryptoService.invalid();
        }
    }

    private static byte[] decodeBase64(String text) {
        try {
            return Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            throw E2eCryptoService.invalid();
        }
    }

    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return MediaType.APPLICATION_JSON.equalsTypeAndSubtype(MediaType.parseMediaType(contentType));
        } catch (InvalidMimeTypeException e) {
            return false;
        }
    }

    /** 密文体上限由明文 JSON 上限推导（base64 膨胀 4/3 + 信封余量）；明文上限本身由 RequestWrapperFilter 负责 */
    static int maxCiphertextBytes(long maxPlaintextBytes) {
        return Math.toIntExact((maxPlaintextBytes + GCM_TAG_BYTES + 2) / 3 * 4 + ENVELOPE_MARGIN_BYTES);
    }

    private byte[] readBody(HttpServletRequest request) throws IOException {
        int limit = maxCiphertextBytes(securityProperties.getMaxJsonBody().toBytes());
        if (request.getContentLengthLong() > limit) {
            throw new CiphertextTooLargeException();
        }
        try (InputStream input = request.getInputStream()) {
            byte[] body = input.readNBytes(limit + 1);
            if (body.length > limit) {
                throw new CiphertextTooLargeException();
            }
            return body;
        }
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, int status, int code, String message) throws IOException {
        log.warn("【E2E】拒绝请求 | {} {} | Code: {}", request.getMethod(), request.getRequestURI(), code);
        jsonWriter.write(response, status, Result.fail(code, message));
    }

    private record Verified(HttpServletRequest request, byte[] key, String nonce) {
    }

    private static final class CiphertextTooLargeException extends RuntimeException {
        CiphertextTooLargeException() {
            super(null, null, false, false);
        }
    }
}
