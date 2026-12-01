package com.alpha.security.crypto;

import com.alpha.cache.util.LocalCacheClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AC5：enabled=false 时行为与无加密一致；prod 未配签名私钥启动失败。 */
class E2eSwitchTest {

    @Test
    void disabledFilterPassesPlainRequestsAndResponsesThrough() throws Exception {
        var fx = new E2eFixture();
        fx.properties.setEnabled(false);
        var request = new MockHttpServletRequest("POST", "/system/user");
        request.setContentType("application/json");
        request.setContent("{\"a\":1}".getBytes(StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        var body = new AtomicReference<String>();

        fx.filter.doFilter(request, response, (req, res) -> {
            body.set(new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            res.getWriter().write("{\"code\":200}");
        });

        assertThat(body.get()).isEqualTo("{\"a\":1}");
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("X-E2E")).isNull();
        assertThat(response.getContentAsString()).isEqualTo("{\"code\":200}");
    }

    @Test
    void disabledFilterIgnoresEncryptionHeadersAndHandshakeStillWorks() throws Exception {
        var fx = new E2eFixture();
        fx.properties.setEnabled(false);
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.removeHeader("X-E2E-Ct");
        var called = new AtomicReference<Boolean>(false);

        fx.filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> called.set(true));

        assertThat(called.get()).isTrue();
        assertThat(fx.service.handshake(new E2eTestClient().clientPub, E2eFixture.DEVICE).kid()).isNotBlank();
    }

    @Test
    void propertiesToStringNeverContainsTheSigningKey() {
        var properties = new E2eProperties();
        properties.setSigningPrivateKey("MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQg-secret");

        assertThat(properties.toString()).doesNotContain("secret").doesNotContain("MIGHAgEA");
    }

    @Test
    void prodWithoutSigningKeyFailsToStart() {
        assertThatThrownBy(() -> new E2eCryptoService(new LocalCacheClient(), new E2eProperties(), prod()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("signing-private-key");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void prodWithABlankSigningKeyFailsToStart(String blank) {
        var properties = new E2eProperties();
        properties.setSigningPrivateKey(blank);

        assertThatThrownBy(() -> new E2eCryptoService(new LocalCacheClient(), properties, prod()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void prodWithEncryptionDisabledMayStartWithoutSigningKey() {
        var properties = new E2eProperties();
        properties.setEnabled(false);

        assertThat(new E2eCryptoService(new LocalCacheClient(), properties, prod()).signingPublicKeySpki()).isNotEmpty();
    }

    @Test
    void nonProdWithoutSigningKeyUsesATemporaryKey() {
        var a = new E2eCryptoService(new LocalCacheClient(), new E2eProperties(), new MockEnvironment());
        var b = new E2eCryptoService(new LocalCacheClient(), new E2eProperties(), new MockEnvironment());

        assertThat(a.signingPublicKeySpki()).isNotEqualTo(b.signingPublicKeySpki());
    }

    @Test
    void configuredSigningKeyIsUsedAndItsPublicKeyDerived() throws Exception {
        KeyPair pair = generate("secp256r1");
        var properties = new E2eProperties();
        properties.setSigningPrivateKey(Base64.getMimeEncoder().encodeToString(pair.getPrivate().getEncoded()));

        var service = new E2eCryptoService(new LocalCacheClient(), properties, prod());

        assertThat(service.signingPublicKeySpki()).isEqualTo(pair.getPublic().getEncoded());
    }

    @ParameterizedTest
    @ValueSource(strings = {"p384", "garbage"})
    void unusableSigningKeyFailsToStart(String kind) throws Exception {
        var properties = new E2eProperties();
        properties.setSigningPrivateKey(kind.equals("p384")
                ? Base64.getEncoder().encodeToString(generate("secp384r1").getPrivate().getEncoded())
                : "not-a-key");

        assertThatThrownBy(() -> new E2eCryptoService(new LocalCacheClient(), properties, new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("signing-private-key");
    }

    private static MockEnvironment prod() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        return environment;
    }

    private static KeyPair generate(String curve) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(curve));
        return generator.generateKeyPair();
    }
}
