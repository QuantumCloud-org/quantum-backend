package com.alpha.security.crypto;

import com.alpha.framework.entity.Result;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import com.alpha.framework.util.ServletJsonWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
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

/**
 * 应用层端到端加密过滤器（线协议 v1）
 * <p>
 * 仅在 Security 过滤链内执行（CorsFilter 之后、TokenAuthenticationFilter 之前）：校验并解密请求，
 * 下游拿到的都是明文。
 */
@Slf4j
public class E2eCryptoFilter extends OncePerRequestFilter {

    static final String HEADER_KID = "X-E2E-Kid";
    static final String HEADER_TS = "X-E2E-Ts";
    static final String HEADER_NONCE = "X-E2E-Nonce";
    static final String HEADER_IV = "X-E2E-Iv";
    static final String HEADER_CT = "X-E2E-Ct";

    /** 客户端时间戳允许偏差 */
    static final long MAX_CLOCK_SKEW_MILLIS = 60_000;

    /** 密文体上限（明文 2MB 上限由 RequestWrapperFilter 负责） */
    static final int MAX_CIPHERTEXT_BYTES = 3 * 1024 * 1024;

    private final E2eCryptoService cryptoService;
    private final E2eProperties properties;
    private final ServletJsonWriter jsonWriter;
    private final ObjectMapper mapper;

    public E2eCryptoFilter(E2eCryptoService cryptoService, E2eProperties properties, ServletJsonWriter jsonWriter, ObjectMapper mapper) {
        this.cryptoService = cryptoService;
        this.properties = properties;
        this.jsonWriter = jsonWriter;
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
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
        filterChain.doFilter(verified.request(), response);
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
        if (Math.abs(System.currentTimeMillis() - Long.parseLong(ts)) > MAX_CLOCK_SKEW_MILLIS) {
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

    private static byte[] readBody(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > MAX_CIPHERTEXT_BYTES) {
            throw new CiphertextTooLargeException();
        }
        try (InputStream input = request.getInputStream()) {
            byte[] body = input.readNBytes(MAX_CIPHERTEXT_BYTES + 1);
            if (body.length > MAX_CIPHERTEXT_BYTES) {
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
