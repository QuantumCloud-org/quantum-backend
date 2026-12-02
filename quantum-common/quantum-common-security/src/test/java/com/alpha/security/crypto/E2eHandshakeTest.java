package com.alpha.security.crypto;

import com.alpha.cache.util.LocalCacheClient;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import static com.alpha.security.crypto.E2eTestClient.b64;
import static com.alpha.security.crypto.E2eTestClient.hex;
import static com.alpha.security.crypto.E2eTestClient.unhex;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AC1：握手往返，客户端独立派生出相同 key，签名以 P1363 格式可被签名公钥验证。 */
class E2eHandshakeTest {

    private final LocalCacheClient cache = new LocalCacheClient();
    private final E2eCryptoService service = new E2eCryptoService(cache, new E2eProperties(), new MockEnvironment());

    @Test
    void clientDerivesTheSameKeyAsTheServer() throws Exception {
        var client = new E2eTestClient();

        HandshakeResponse response = service.handshake(client.clientPub, "device-1");

        assertThat(response.v()).isEqualTo(1);
        assertThat(response.kid()).matches("[A-Za-z0-9_-]{22}");
        assertThat(Base64.getDecoder().decode(response.salt())).hasSize(32);
        assertThat(Base64.getDecoder().decode(response.serverPub())).hasSize(65).startsWith((byte) 0x04);
        assertThat(response.expiresIn()).isEqualTo(1800);

        E2eSession session = service.findSession(response.kid());
        assertThat(session).isNotNull();
        assertThat(session.deviceId()).isEqualTo("device-1");
        assertThat(client.deriveKey(response.serverPub(), response.salt())).isEqualTo(session.key());
    }

    @Test
    void eachHandshakeUsesFreshEphemeralKeysSaltAndKid() {
        var client = new E2eTestClient();

        HandshakeResponse first = service.handshake(client.clientPub, "device-1");
        HandshakeResponse second = service.handshake(client.clientPub, "device-1");

        assertThat(second.kid()).isNotEqualTo(first.kid());
        assertThat(second.serverPub()).isNotEqualTo(first.serverPub());
        assertThat(second.salt()).isNotEqualTo(first.salt());
    }

    @Test
    void signatureIsP1363AndVerifiesWithTheServerKey() throws Exception {
        var client = new E2eTestClient();
        PublicKey signingKey = KeyFactory.getInstance("EC")
                .generatePublic(new X509EncodedKeySpec(service.signingPublicKeySpki()));

        for (int i = 0; i < 50; i++) {
            HandshakeResponse response = service.handshake(client.clientPub, "device-1");
            byte[] sig = Base64.getDecoder().decode(response.sig());
            String message = "quantum-e2e-v1|" + client.clientPub + "|" + response.serverPub() + "|" + response.salt() + "|" + response.kid();

            Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
            verifier.initVerify(signingKey);
            verifier.update(message.getBytes(StandardCharsets.UTF_8));
            assertThat(sig).hasSize(64);
            assertThat(verifier.verify(sig)).isTrue();
        }
    }

    @Test
    void derSignatureWithPaddedAndShortIntegersConvertsToFixedWidth() {
        // r 为 33 字节（前导 0x00），s 为 31 字节
        byte[] r = new byte[33];
        r[1] = (byte) 0x80;
        r[32] = 0x01;
        byte[] s = new byte[31];
        s[0] = 0x7f;
        s[30] = 0x02;
        byte[] der = new byte[2 + 2 + r.length + 2 + s.length];
        der[0] = 0x30;
        der[1] = (byte) (der.length - 2);
        der[2] = 0x02;
        der[3] = (byte) r.length;
        System.arraycopy(r, 0, der, 4, r.length);
        der[4 + r.length] = 0x02;
        der[5 + r.length] = (byte) s.length;
        System.arraycopy(s, 0, der, 6 + r.length, s.length);

        byte[] p1363 = E2eCrypto.derToP1363(der);

        assertThat(p1363).hasSize(64);
        assertThat(p1363[0]).isEqualTo((byte) 0x80);
        assertThat(p1363[31]).isEqualTo((byte) 0x01);
        assertThat(p1363[32]).isEqualTo((byte) 0x00);
        assertThat(p1363[33]).isEqualTo((byte) 0x7f);
        assertThat(p1363[63]).isEqualTo((byte) 0x02);
    }

    /** RFC 5869 附录 A.1（SHA-256）已知答案。 */
    @Test
    void hkdfMatchesRfc5869TestCase1() {
        byte[] okm = E2eCrypto.hkdf(unhex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"),
                unhex("000102030405060708090a0b0c"), unhex("f0f1f2f3f4f5f6f7f8f9"), 42);

        assertThat(hex(okm)).isEqualTo("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865");
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "uncompressed-prefix", "off-curve", "non-canonical", "not-base64"})
    void invalidClientPublicKeysAreRejected(String kind) {
        String pub = invalidPub(kind);

        assertThatThrownBy(() -> service.handshake(pub, "device-1"))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(ResultCode.E2E_INVALID.getCode()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "has space", "x\ny"})
    void handshakeRequiresAUsableDeviceId(String deviceId) {
        var client = new E2eTestClient();

        assertThatThrownBy(() -> service.handshake(client.clientPub, deviceId))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(ResultCode.E2E_INVALID.getCode()));
        assertThatThrownBy(() -> service.handshake(client.clientPub, null)).isInstanceOf(BizException.class);
    }

    @Test
    void controllerRejectsOtherProtocolVersionsAndLimitsHandshakesPerIp() {
        var properties = new E2eProperties();
        properties.setHandshakeRatePerMinute(2);
        var controller = new CryptoController(service, properties, cache, new MockEnvironment());
        var client = new E2eTestClient();

        assertThatThrownBy(() -> controller.handshake(new HandshakeRequest(2, client.clientPub), "device-1"))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(ResultCode.E2E_INVALID.getCode()));
        assertThat(controller.handshake(new HandshakeRequest(1, client.clientPub), "device-1").getData().kid()).isNotBlank();
        assertThatThrownBy(() -> controller.handshake(new HandshakeRequest(1, client.clientPub), "device-1"))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(ResultCode.RATE_LIMIT_EXCEEDED.getCode()));
    }

    @Test
    void serverKeyIsPublishedOnlyOutsideProd() {
        var dev = new CryptoController(service, new E2eProperties(), cache, new MockEnvironment());
        var prodEnvironment = new MockEnvironment();
        prodEnvironment.setActiveProfiles("prod");
        var prod = new CryptoController(service, new E2eProperties(), cache, prodEnvironment);

        assertThat(dev.serverKey().getData().spki()).isEqualTo(b64(service.signingPublicKeySpki()));
        assertThatThrownBy(prod::serverKey)
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(ResultCode.DATA_NOT_FOUND.getCode()));
    }

    private static String invalidPub(String kind) {
        byte[] valid = Base64.getDecoder().decode(new E2eTestClient().clientPub);
        return switch (kind) {
            case "short" -> b64(java.util.Arrays.copyOf(valid, 64));
            case "uncompressed-prefix" -> {
                valid[0] = 0x02;
                yield b64(valid);
            }
            case "off-curve" -> {
                valid[64] ^= 0x01;
                yield b64(valid);
            }
            case "non-canonical" -> b64(valid).replace("=", "");
            default -> "%%%";
        };
    }

    /**
     * JacksonConfig 把 Long/long 全局序列化为字符串（防 JS 精度丢失），而线协议 v1 要求 expiresIn 为 JSON 数字；
     * 浏览器联调时前端因收到 "1800" 拒绝握手。数值字段须用 int，避免落入该序列化规则。
     */
    @Test
    void numericWireFieldsAvoidTheGlobalLongToStringRule() throws Exception {
        for (var component : HandshakeResponse.class.getRecordComponents()) {
            assertThat(component.getType())
                    .as("HandshakeResponse.%s", component.getName())
                    .isNotIn(long.class, Long.class);
        }
        assertThat(HandshakeResponse.class.getRecordComponents()[4].getType()).isEqualTo(int.class);
    }
}
