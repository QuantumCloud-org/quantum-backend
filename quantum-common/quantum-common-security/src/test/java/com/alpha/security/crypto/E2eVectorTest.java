package com.alpha.security.crypto;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import javax.crypto.Cipher;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import static com.alpha.security.crypto.E2eTestClient.b64;
import static com.alpha.security.crypto.E2eTestClient.hex;
import static com.alpha.security.crypto.E2eTestClient.unhex;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 跨语言一致性向量（线协议 v1）：前端 x-1-e2e-crypto-fe 用同一组常量做 WebCrypto 一致性测试。
 * <p>
 * 私钥标量仅为公开测试向量，不是任何环境的真实密钥；签名向量只给公钥与签名（私钥生成后即丢弃）。
 */
class E2eVectorTest {

    static final String CLIENT_PRIV = "1111111111111111111111111111111111111111111111111111111111111111";
    static final String SERVER_PRIV = "2222222222222222222222222222222222222222222222222222222222222222";
    static final String SALT = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    static final String KID = "AAECAwQFBgcICQoLDA0ODw";
    static final String NONCE = b64(unhex("a0a1a2a3a4a5a6a7a8a9aaabacadaeaf"));
    static final String TS = "1764547200000";
    static final String REQ_IV = "000102030405060708090a0b";
    static final String REQ_PLAINTEXT = "{\"username\":\"alice\",\"nick\":\"张三\"}";
    static final String REQ_AAD = "POST\n/system/user?deptId=1\n" + TS + "\n" + NONCE + "\n" + KID;
    static final String GET_AAD = "GET\n/system/user/list?pageNum=1&pageSize=10\n" + TS + "\n" + NONCE + "\n" + KID;
    static final String RESP_IV = "0c0d0e0f1011121314151617";
    static final String RESP_PLAINTEXT = "{\"code\":200,\"message\":\"操作成功\"}";
    static final String RESP_AAD = "resp\n" + NONCE;

    static final String CLIENT_PUB = "040217e617f0b6443928278f96999e69a23a4f2c152bdf6d6cdf66e5b80282d4ed"
            + "194a7debcb97712d2dda3ca85aa8765a56f45fc758599652f2897c65306e5794";
    static final String SERVER_PUB = "04d65a93977caa3d1b081852ff57a79e465f1660577304baead505dd3a48589cf3"
            + "50185e895372df6221ea3a137557e473fddb6755f05bd507c3c533fce9c91285";
    static final String SHARED = "ccfc261f58193c98ca4ad4a53bbac6f0ee29bc4d48438090446908622ca79af6";
    static final String KEY = "fabfae1bde6775805535428db96c8e566b5839fcf15ff46a28ac623775165050";
    static final String REQ_CT = "d8fd5a6602d599c3a6179c9e41022e040ccf8ba7a6621aa07cb3aebef454af19"
            + "3b27c206ad8d1dcf0d8fd7775363d124050f0c34";
    static final String GET_CT = "cf4f0292cc4b2d7ed1534782134cdd23";
    static final String RESP_CT = "9981baaeb916098dcf2fb0dc26b7af80462f291e0e21e2013ffe54a895b6949c"
            + "7d998cf066ea3ea07b04685df8b44d11fbc227c733";

    /** 签名向量：一次性生成的 P-256 公钥（SPKI base64）与对握手转录的 P1363 签名 */
    static final String SIGNING_SPKI = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE1zbt3aA2La9oXRarN9CrcVHGraCxWh0/"
            + "vhu5DItdt/R3u1j6rlxII/tdo2oMblj0/GlgztkDggIaMRGtFmjgyQ==";
    static final String SIG = "NOf2g1l6nW/WcJNoVUUUGr5p37jiW+NXQjycgpQZUkC26OD7Af72scVImvQ8rh20Escw/pS9s97+IgHlNC8lSA==";

    private static final byte[] INFO = "quantum-e2e-v1".getBytes(StandardCharsets.UTF_8);

    @Test
    void publicKeysAreDerivedFromTheFixedScalars() throws Exception {
        assertThat(hex(E2eCrypto.encodePoint(E2eCrypto.derivePublic(privateKey(CLIENT_PRIV))))).isEqualTo(CLIENT_PUB);
        assertThat(hex(E2eCrypto.encodePoint(E2eCrypto.derivePublic(privateKey(SERVER_PRIV))))).isEqualTo(SERVER_PUB);
        assertThat(E2eCrypto.derivePublic(privateKey("01")).getW()).isEqualTo(E2eCrypto.P256.getGenerator());
    }

    @Test
    void bothSidesAgreeOnSharedSecretAndKey() throws Exception {
        byte[] serverSide = E2eCrypto.ecdh(privateKey(SERVER_PRIV), E2eCrypto.decodePoint(unhex(CLIENT_PUB)));
        byte[] clientSide = E2eCrypto.ecdh(privateKey(CLIENT_PRIV), E2eCrypto.decodePoint(unhex(SERVER_PUB)));

        assertThat(hex(serverSide)).isEqualTo(SHARED);
        assertThat(hex(clientSide)).isEqualTo(SHARED);
        assertThat(hex(E2eCrypto.hkdf(serverSide, unhex(SALT), INFO, 32))).isEqualTo(KEY);
    }

    @Test
    void requestAndResponseCiphertextsMatch() throws Exception {
        byte[] key = unhex(KEY);

        assertThat(hex(E2eCrypto.seal(key, unhex(REQ_IV), utf8(REQ_PLAINTEXT), utf8(REQ_AAD)))).isEqualTo(REQ_CT);
        assertThat(hex(E2eCrypto.seal(key, unhex(REQ_IV), new byte[0], utf8(GET_AAD)))).isEqualTo(GET_CT);
        assertThat(hex(E2eCrypto.seal(key, unhex(RESP_IV), utf8(RESP_PLAINTEXT), utf8(RESP_AAD)))).isEqualTo(RESP_CT);
        assertThat(new String(E2eCrypto.open(key, unhex(REQ_IV), unhex(REQ_CT), utf8(REQ_AAD)), StandardCharsets.UTF_8))
                .isEqualTo(REQ_PLAINTEXT);
        assertThat(new String(E2eTestClient.gcm(Cipher.DECRYPT_MODE, key, unhex(RESP_IV), unhex(RESP_CT), RESP_AAD), StandardCharsets.UTF_8))
                .isEqualTo(RESP_PLAINTEXT);
    }

    @Test
    void filterBuildsExactlyTheContractAad() {
        var post = new MockHttpServletRequest("POST", "/api/system/user");
        post.setContextPath("/api");
        post.setQueryString("deptId=1");
        var get = new MockHttpServletRequest("GET", "/system/user/list");
        get.setQueryString("pageNum=1&pageSize=10");

        assertThat(E2eCryptoFilter.aad(post, TS, NONCE, KID)).isEqualTo(utf8(REQ_AAD));
        assertThat(E2eCryptoFilter.aad(get, TS, NONCE, KID)).isEqualTo(utf8(GET_AAD));
    }

    @Test
    void handshakeSignatureVerifiesInP1363() throws Exception {
        String transcript = "quantum-e2e-v1|" + b64(unhex(CLIENT_PUB)) + "|" + b64(unhex(SERVER_PUB)) + "|" + b64(unhex(SALT)) + "|" + KID;
        PublicKey signingKey = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(SIGNING_SPKI)));
        Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(signingKey);
        verifier.update(utf8(transcript));

        assertThat(verifier.verify(Base64.getDecoder().decode(SIG))).isTrue();
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    static ECPrivateKey privateKey(String hex) throws Exception {
        return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1, unhex(hex)), E2eCrypto.P256));
    }
}
