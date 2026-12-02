package com.alpha.security.config;

import com.alpha.cache.util.CacheClient;
import com.alpha.cache.util.LocalCacheClient;
import com.alpha.framework.config.JacksonConfig;
import com.alpha.framework.config.TrustedProxyProperties;
import com.alpha.framework.util.IpUtil;
import com.alpha.framework.util.ServletJsonWriter;
import com.alpha.security.crypto.E2eCryptoService;
import com.alpha.security.crypto.E2eProperties;
import com.alpha.security.filter.RateLimitFilter;
import com.alpha.security.filter.RepeatSubmitFilter;
import com.alpha.security.filter.TrustedForwardedProtoFilter;
import com.alpha.security.handler.AccessDeniedHandlerImpl;
import com.alpha.security.handler.AuthenticationEntryPointImpl;
import com.alpha.security.handler.LogoutSuccessHandlerImpl;
import com.alpha.security.token.TokenService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * AC1：只有受信代理转发的 X-Forwarded-Proto=https 才让请求视为安全并下发 HSTS，伪造头不生效，remoteAddr 不被改写。
 * AC3：不再下发 X-XSS-Protection，下发 Referrer-Policy 与 Permissions-Policy，API 响应 CSP 维持。
 */
class TransportSecurityTest {

    private static final String PROXY = "10.0.0.5";
    private static final String CLIENT = "198.51.100.7";

    private AnnotationConfigWebApplicationContext context;

    @BeforeEach
    void start() {
        new TrustedProxyProperties().setCidrs(List.of("10.0.0.0/8"));
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(Beans.class, SecurityConfig.class);
        context.refresh();
    }

    @AfterEach
    void stop() {
        context.close();
        new TrustedProxyProperties().setCidrs(List.of());
        SecurityContextHolder.clearContext();
    }

    @Test
    void httpsForwardedByATrustedProxyGetsHsts() throws Exception {
        var response = send(request(PROXY, "https"), new MockFilterChain());

        assertThat(response.getHeader("Strict-Transport-Security"))
                .contains("max-age=31536000").contains("includeSubDomains");
    }

    @Test
    void forwardedProtoFromAnUntrustedAddressIsIgnored() throws Exception {
        var terminal = new MockFilterChain();

        var response = send(request(CLIENT, "https"), terminal);

        assertThat(response.getHeader("Strict-Transport-Security")).isNull();
        assertThat(terminal.getRequest().isSecure()).isFalse();
        assertThat(((HttpServletRequest) terminal.getRequest()).getScheme()).isEqualTo("http");
    }

    @Test
    void httpsForwardedByATrustedProxyRebuildsRequestUrlOnTheDefaultPort() throws Exception {
        var terminal = new MockFilterChain();

        send(request(PROXY, "https"), terminal);

        var forwarded = (HttpServletRequest) terminal.getRequest();
        assertThat(forwarded.getServerPort()).isEqualTo(443);
        assertThat(forwarded.getRequestURL()).hasToString("https://localhost/crypto/server-key");
    }

    @Test
    void forwardedPortFromATrustedProxyIsUsedInTheRequestUrl() throws Exception {
        var request = request(PROXY, "https");
        request.addHeader("X-Forwarded-Port", "8443");
        var terminal = new MockFilterChain();

        send(request, terminal);

        var forwarded = (HttpServletRequest) terminal.getRequest();
        assertThat(forwarded.getServerPort()).isEqualTo(8443);
        assertThat(forwarded.getRequestURL()).hasToString("https://localhost:8443/crypto/server-key");
    }

    @Test
    void multiHopForwardedValuesUseTheClientMostEntry() throws Exception {
        var request = request(PROXY, " https , http");
        request.addHeader("X-Forwarded-Port", " 8443 ,443");
        var terminal = new MockFilterChain();

        send(request, terminal);

        var forwarded = (HttpServletRequest) terminal.getRequest();
        assertThat(forwarded.isSecure()).isTrue();
        assertThat(forwarded.getRequestURL()).hasToString("https://localhost:8443/crypto/server-key");
    }

    @Test
    void unparsableForwardedPortFallsBackToTheSchemeDefault() throws Exception {
        var request = request(PROXY, "https");
        request.addHeader("X-Forwarded-Port", "x443");
        var terminal = new MockFilterChain();

        send(request, terminal);

        var forwarded = (HttpServletRequest) terminal.getRequest();
        assertThat(forwarded.getServerPort()).isEqualTo(443);
        assertThat(forwarded.getRequestURL()).hasToString("https://localhost/crypto/server-key");
    }

    @Test
    void forwardedPortFromAnUntrustedAddressIsIgnored() throws Exception {
        var request = request(CLIENT, "https");
        request.addHeader("X-Forwarded-Port", "8443");
        var terminal = new MockFilterChain();

        send(request, terminal);

        var direct = (HttpServletRequest) terminal.getRequest();
        assertThat(direct.getServerPort()).isEqualTo(80);
        assertThat(direct.getRequestURL()).hasToString("http://localhost/crypto/server-key");
    }

    @Test
    void plainHttpForwardedByATrustedProxyGetsNoHsts() throws Exception {
        assertThat(send(request(PROXY, "http"), new MockFilterChain()).getHeader("Strict-Transport-Security")).isNull();
    }

    @Test
    void clientIpIsStillResolvedByIpUtilThroughTheTrustedChain() throws Exception {
        var trusted = request(PROXY, "https");
        trusted.addHeader("X-Forwarded-For", "203.0.113.1, " + CLIENT);
        var spoofed = request(CLIENT, "https");
        spoofed.addHeader("X-Forwarded-For", "203.0.113.1");
        var viaProxy = new MockFilterChain();
        var direct = new MockFilterChain();

        send(trusted, viaProxy);
        send(spoofed, direct);

        assertThat(viaProxy.getRequest().getRemoteAddr()).isEqualTo(PROXY);
        assertThat(IpUtil.getClientIp((HttpServletRequest) viaProxy.getRequest())).isEqualTo(CLIENT);
        assertThat(IpUtil.getClientIp((HttpServletRequest) direct.getRequest())).isEqualTo(CLIENT);
    }

    @Test
    void forwardedProtoFilterRunsBeforeSpringSecurity() {
        FilterRegistrationBean<?> registration = context.getBean("trustedForwardedProtoFilterRegistration", FilterRegistrationBean.class);

        assertThat(registration.isEnabled()).isTrue();
        assertThat(registration.getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
    }

    @Test
    void responseCarriesModernSecurityHeaders() throws Exception {
        var response = send(request(PROXY, "https"), new MockFilterChain());

        assertThat(response.getHeader("X-XSS-Protection")).isNull();
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("strict-origin-when-cross-origin");
        assertThat(response.getHeader("Permissions-Policy")).isEqualTo("camera=(), microphone=(), geolocation=()");
        assertThat(response.getHeader("Content-Security-Policy")).contains("default-src 'self'");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("SAMEORIGIN");
    }

    private static MockHttpServletRequest request(String remoteAddr, String forwardedProto) {
        var request = new MockHttpServletRequest("GET", "/crypto/server-key");
        request.setServletPath("/crypto/server-key");
        request.setRemoteAddr(remoteAddr);
        request.addHeader("X-Forwarded-Proto", forwardedProto);
        return request;
    }

    /** 与容器一致：受信转发过滤器（servlet 级）在 Spring Security 过滤链之前。 */
    private MockHttpServletResponse send(MockHttpServletRequest request, MockFilterChain terminal) throws Exception {
        var response = new MockHttpServletResponse();
        Filter security = context.getBean("springSecurityFilterChain", Filter.class);
        context.getBean(TrustedForwardedProtoFilter.class)
                .doFilter(request, response, (req, res) -> security.doFilter(req, res, terminal));
        return response;
    }

    @Configuration
    static class Beans {

        @Bean
        JsonMapper jsonMapper() {
            return new JacksonConfig().jsonMapper();
        }

        @Bean
        ServletJsonWriter servletJsonWriter(JsonMapper mapper) {
            return new ServletJsonWriter(mapper);
        }

        @Bean
        CacheClient cacheClient() {
            return new LocalCacheClient();
        }

        @Bean
        SecurityProperties securityProperties() {
            return new SecurityProperties();
        }

        @Bean
        E2eProperties e2eProperties() {
            return new E2eProperties();
        }

        @Bean
        E2eCryptoService e2eCryptoService(CacheClient cacheClient, E2eProperties properties, Environment environment) {
            return new E2eCryptoService(cacheClient, properties, environment);
        }

        @Bean
        TokenService tokenService() {
            return mock(TokenService.class);
        }

        @Bean
        AuthenticationEntryPointImpl authenticationEntryPoint(ServletJsonWriter writer) {
            return new AuthenticationEntryPointImpl(writer);
        }

        @Bean
        AccessDeniedHandlerImpl accessDeniedHandler(ServletJsonWriter writer) {
            return new AccessDeniedHandlerImpl(writer);
        }

        @Bean
        LogoutSuccessHandlerImpl logoutSuccessHandler() {
            return mock(LogoutSuccessHandlerImpl.class);
        }

        @Bean
        RepeatSubmitFilter repeatSubmitFilter(CacheClient cacheClient, ServletJsonWriter writer, SecurityProperties properties) {
            return new RepeatSubmitFilter(cacheClient, writer, properties);
        }

        @Bean
        RateLimitFilter rateLimitFilter(CacheClient cacheClient, ServletJsonWriter writer, SecurityProperties properties) {
            return new RateLimitFilter(cacheClient, writer, properties);
        }

        @Bean
        UserDetailsService userDetailsService() {
            return mock(UserDetailsService.class);
        }

        @Bean
        UserDetailsPasswordService userDetailsPasswordService() {
            return mock(UserDetailsPasswordService.class);
        }
    }
}
