package com.alpha.security.crypto;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.CacheClient;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * 端到端加密会话服务：握手协商、会话/nonce 存取、响应加密。
 */
@Slf4j
@Service
public class E2eCryptoService {

    public static final int VERSION = 1;
    public static final String PROTOCOL = "quantum-e2e-v1";

    static final int NONCE_BYTES = 16;
    static final int IV_BYTES = 12;
    /** nonce 保留期 = 2×时钟偏差（时间戳可落在 ±skew 内）+ 此余量 */
    private static final Duration NONCE_TTL_MARGIN = Duration.ofSeconds(60);

    private static final int KEY_BYTES = 32;
    private static final int SALT_BYTES = 32;
    private static final int KID_BYTES = 16;
    private static final int POINT_BYTES = 65;
    private static final String SESSION_SEPARATOR = "|";
    private static final Pattern DEVICE_ID = Pattern.compile("[A-Za-z0-9_.:-]{1,128}");
    private static final Pattern KID = Pattern.compile("[A-Za-z0-9_-]{22}");
    private static final byte[] INFO = PROTOCOL.getBytes(StandardCharsets.UTF_8);

    private final CacheClient cacheClient;
    private final E2eProperties properties;
    private final SecureRandom random = new SecureRandom();
    private final PrivateKey signingKey;
    private final byte[] signingPublicKeySpki;

    public E2eCryptoService(CacheClient cacheClient, E2eProperties properties, Environment environment) {
        this.cacheClient = cacheClient;
        this.properties = properties;
        KeyPair signing = loadSigningKey(properties, environment.matchesProfiles("prod"));
        this.signingKey = signing.getPrivate();
        this.signingPublicKeySpki = signing.getPublic().getEncoded();
    }

    /**
     * 握手：校验客户端公钥，生成临时 ECDH 密钥对，派生会话密钥并签名握手转录。
     */
    public HandshakeResponse handshake(String clientPub, String deviceId) {
        if (deviceId == null || !DEVICE_ID.matcher(deviceId).matches()) {
            throw invalid();
        }
        byte[] clientPoint = decodeCanonical(clientPub, POINT_BYTES);
        byte[] shared = null;
        byte[] key = null;
        try {
            ECPublicKey clientKey = E2eCrypto.decodePoint(clientPoint);
            KeyPair ephemeral = E2eCrypto.generateKeyPair(random);
            shared = E2eCrypto.ecdh(ephemeral.getPrivate(), clientKey);
            byte[] salt = randomBytes(SALT_BYTES);
            key = E2eCrypto.hkdf(shared, salt, INFO, KEY_BYTES);
            String kid = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(KID_BYTES));
            String serverPub = b64(E2eCrypto.encodePoint((ECPublicKey) ephemeral.getPublic()));
            String saltText = b64(salt);
            String transcript = PROTOCOL + "|" + clientPub + "|" + serverPub + "|" + saltText + "|" + kid;
            String sig = b64(E2eCrypto.sign(signingKey, transcript.getBytes(StandardCharsets.UTF_8)));
            cacheClient.set(CacheKeyConstant.CRYPTO_SESSION + kid, b64(key) + SESSION_SEPARATOR + deviceId, properties.getSessionTtl());
            return new HandshakeResponse(VERSION, kid, serverPub, saltText, Math.toIntExact(properties.getSessionTtl().toSeconds()), sig);
        } catch (GeneralSecurityException e) {
            throw invalid();
        } finally {
            wipe(shared);
            wipe(key);
        }
    }

    /** 查询会话；kid 格式非法抛 E2E_INVALID，不存在或已过期返回 null。 */
    public E2eSession findSession(String kid) {
        if (kid == null || !KID.matcher(kid).matches()) {
            throw invalid();
        }
        String stored = cacheClient.get(CacheKeyConstant.CRYPTO_SESSION + kid);
        if (stored == null) {
            return null;
        }
        int separator = stored.indexOf(SESSION_SEPARATOR);
        if (separator <= 0) {
            return null;
        }
        return new E2eSession(Base64.getDecoder().decode(stored.substring(0, separator)), stored.substring(separator + 1));
    }

    /** 记录 nonce；已存在（重放）返回 false。 */
    public boolean registerNonce(String kid, String nonce) {
        Duration ttl = properties.getClockSkew().multipliedBy(2).plus(NONCE_TTL_MARGIN);
        return cacheClient.setIfAbsent(CacheKeyConstant.CRYPTO_NONCE + kid + ":" + nonce, "1", ttl);
    }

    /** 会话滑动续期。 */
    public void touch(String kid) {
        cacheClient.expire(CacheKeyConstant.CRYPTO_SESSION + kid, properties.getSessionTtl());
    }

    /** 加密响应体：{@code {"v":1,"iv":…,"ct":…}}，AAD = {@code "resp\n" + nonce}。 */
    public byte[] sealResponse(byte[] key, String nonce, byte[] plaintext) {
        byte[] iv = randomBytes(IV_BYTES);
        byte[] ct = E2eCrypto.seal(key, iv, plaintext, ("resp\n" + nonce).getBytes(StandardCharsets.UTF_8));
        return ("{\"v\":" + VERSION + ",\"iv\":\"" + b64(iv) + "\",\"ct\":\"" + b64(ct) + "\"}").getBytes(StandardCharsets.UTF_8);
    }

    /** 签名公钥（X.509 SubjectPublicKeyInfo DER）。 */
    public byte[] signingPublicKeySpki() {
        return signingPublicKeySpki.clone();
    }

    /**
     * 严格 base64 解码：必须是标准字母表、带填充的规范编码且长度固定，否则 E2E_INVALID。
     */
    static byte[] decodeCanonical(String text, int expectedBytes) {
        if (text == null) {
            throw invalid();
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        if (bytes.length != expectedBytes || !b64(bytes).equals(text)) {
            throw invalid();
        }
        return bytes;
    }

    static BizException invalid() {
        return new BizException(ResultCode.E2E_INVALID);
    }

    static String b64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private byte[] randomBytes(int size) {
        byte[] bytes = new byte[size];
        random.nextBytes(bytes);
        return bytes;
    }

    private KeyPair loadSigningKey(E2eProperties properties, boolean prod) {
        String encoded = properties.getSigningPrivateKey();
        if (encoded == null || encoded.isBlank()) {
            if (prod && properties.isEnabled()) {
                throw new IllegalStateException("security.crypto.signing-private-key 未配置，prod 开启端到端加密时禁止启动");
            }
            log.warn("【E2E】未配置 security.crypto.signing-private-key，已生成临时签名密钥（重启即失效，前端需重新信任 /crypto/server-key）");
            return E2eCrypto.generateKeyPair(random);
        }
        try {
            byte[] der = Base64.getDecoder().decode(encoded.replaceAll("\\s", ""));
            PrivateKey privateKey = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der));
            Arrays.fill(der, (byte) 0);
            if (!(privateKey instanceof ECPrivateKey ecKey) || !E2eCrypto.isP256(ecKey.getParams())) {
                throw new IllegalStateException("security.crypto.signing-private-key 必须是 P-256 私钥");
            }
            return new KeyPair(E2eCrypto.derivePublic(ecKey), privateKey);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("security.crypto.signing-private-key 不是有效的 PKCS#8 base64 私钥");
        }
    }

    private static void wipe(byte[] bytes) {
        if (bytes != null) {
            Arrays.fill(bytes, (byte) 0);
        }
    }
}
