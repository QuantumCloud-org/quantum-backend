package com.alpha.security.crypto;

import com.alpha.cache.util.LocalCacheClient;
import com.alpha.framework.config.JacksonConfig;
import com.alpha.framework.util.ServletJsonWriter;
import com.alpha.security.config.SecurityProperties;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Cipher;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static com.alpha.security.crypto.E2eTestClient.b64;
import static com.alpha.security.crypto.E2eTestClient.random;

/**
 * 过滤器测试夹具：真实的握手服务 + 内存缓存，客户端侧加解密由 {@link E2eTestClient} 独立完成。
 */
final class E2eFixture {

    static final String DEVICE = "device-1";

    final ObjectMapper mapper = new JacksonConfig().jsonMapper();
    final ServletJsonWriter jsonWriter = new ServletJsonWriter(mapper);
    final LocalCacheClient cache;
    final E2eProperties properties;
    final E2eCryptoService service;
    final E2eCryptoFilter filter;

    final String kid;
    final byte[] key;

    E2eFixture() {
        this(new E2eProperties(), new LocalCacheClient());
    }

    E2eFixture(E2eProperties properties) {
        this(properties, new LocalCacheClient());
    }

    E2eFixture(SecurityProperties securityProperties) {
        this(new E2eCryptoService(new LocalCacheClient(), new E2eProperties(), new MockEnvironment()),
                new LocalCacheClient(), new E2eProperties(), securityProperties);
    }

    private E2eFixture(E2eProperties properties, LocalCacheClient cache) {
        this(new E2eCryptoService(cache, properties, new MockEnvironment()), cache, properties);
    }

    /** 复用外部（如 Spring 上下文中）的握手服务与缓存。 */
    E2eFixture(E2eCryptoService service, LocalCacheClient cache) {
        this(service, cache, new E2eProperties());
    }

    private E2eFixture(E2eCryptoService service, LocalCacheClient cache, E2eProperties properties) {
        this(service, cache, properties, new SecurityProperties());
    }

    private E2eFixture(E2eCryptoService service, LocalCacheClient cache, E2eProperties properties,
                       SecurityProperties securityProperties) {
        this.cache = cache;
        this.properties = properties;
        this.service = service;
        this.filter = new E2eCryptoFilter(service, properties, securityProperties, jsonWriter, mapper);
        try {
            var client = new E2eTestClient();
            HandshakeResponse response = service.handshake(client.clientPub, DEVICE);
            this.kid = response.kid();
            this.key = client.deriveKey(response.serverPub(), response.salt());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 按协议构造加密请求；body 为 null 时用 X-E2E-Ct 认证空明文。 */
    MockHttpServletRequest encrypted(String method, String path, String query, String body) {
        return encrypted(method, path, query, body, System.currentTimeMillis(), b64(random(16)));
    }

    MockHttpServletRequest encrypted(String method, String path, String query, String body, long ts, String nonce) {
        try {
            byte[] iv = random(12);
            String aad = method + "\n" + (query == null ? path : path + "?" + query) + "\n" + ts + "\n" + nonce + "\n" + kid;
            byte[] plaintext = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            String ct = b64(E2eTestClient.gcm(Cipher.ENCRYPT_MODE, key, iv, plaintext, aad));

            var request = new MockHttpServletRequest(method, path);
            request.setServletPath(path);
            request.setQueryString(query);
            request.addHeader("X-E2E-Kid", kid);
            request.addHeader("X-E2E-Ts", String.valueOf(ts));
            request.addHeader("X-E2E-Nonce", nonce);
            request.addHeader("X-E2E-Iv", b64(iv));
            request.addHeader("X-Device-Id", DEVICE);
            if (body == null) {
                request.addHeader("X-E2E-Ct", ct);
            } else {
                request.setContentType("application/json");
                request.setContent(("{\"ct\":\"" + ct + "\"}").getBytes(StandardCharsets.UTF_8));
            }
            return request;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 客户端侧解密响应：校验 X-E2E 头与 AAD = "resp\n" + nonce。 */
    String decrypt(MockHttpServletResponse response, String nonce) throws Exception {
        if (!"1".equals(response.getHeader("X-E2E"))) {
            throw new AssertionError("response is not encrypted: " + response.getContentAsString());
        }
        JsonNode body = mapper.readTree(response.getContentAsByteArray());
        if (body.size() != 3 || body.get("v").asInt() != 1) {
            throw new AssertionError("unexpected envelope: " + body);
        }
        byte[] iv = Base64.getDecoder().decode(body.get("iv").asString());
        byte[] ct = Base64.getDecoder().decode(body.get("ct").asString());
        return new String(E2eTestClient.gcm(Cipher.DECRYPT_MODE, key, iv, ct, "resp\n" + nonce), StandardCharsets.UTF_8);
    }

    static String nonceOf(MockHttpServletRequest request) {
        return request.getHeader("X-E2E-Nonce");
    }
}
