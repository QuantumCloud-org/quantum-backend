package com.alpha.security.crypto;

import com.alpha.cache.util.CacheClient;
import com.alpha.cache.util.LocalCacheClient;
import com.alpha.framework.config.JacksonConfig;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.util.ServletJsonWriter;
import com.alpha.security.config.SecurityConfig;
import com.alpha.security.config.SecurityProperties;
import com.alpha.security.filter.RateLimitFilter;
import com.alpha.security.filter.RepeatSubmitFilter;
import com.alpha.security.filter.TokenAuthenticationFilter;
import com.alpha.security.handler.AccessDeniedHandlerImpl;
import com.alpha.security.handler.AuthenticationEntryPointImpl;
import com.alpha.security.handler.LogoutSuccessHandlerImpl;
import com.alpha.security.token.TokenService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.access.ExceptionTranslationFilter;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.firewall.FirewalledRequest;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * AC4：真实 SecurityConfig 过滤链中 E2eCryptoFilter 位于 CORS 之后、认证与异常处理之前，
 * 其后过滤器（AuthenticationEntryPoint 等）写出的错误同样被加密。
 */
class E2eSecurityChainTest {

    private AnnotationConfigWebApplicationContext context;
    private E2eFixture fx;

    @BeforeEach
    void start() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(Beans.class, SecurityConfig.class);
        context.refresh();
        fx = new E2eFixture(context.getBean(E2eCryptoService.class), (LocalCacheClient) context.getBean(CacheClient.class));
    }

    @AfterEach
    void stop() {
        context.close();
        SecurityContextHolder.clearContext();
    }

    @Test
    void filterSitsAfterCorsAndBeforeLogoutAuthenticationAndExceptionHandling() {
        List<Class<?>> order = context.getBean(FilterChainProxy.class).getFilters("/system/user/list").stream()
                .<Class<?>>map(Filter::getClass).toList();

        int e2e = order.indexOf(E2eCryptoFilter.class);
        assertThat(e2e).isPositive();
        assertThat(order.indexOf(CorsFilter.class)).isEqualTo(e2e - 1);
        assertThat(order.indexOf(LogoutFilter.class)).isGreaterThan(e2e);
        assertThat(order.indexOf(TokenAuthenticationFilter.class)).isGreaterThan(e2e);
        assertThat(order.indexOf(ExceptionTranslationFilter.class)).isGreaterThan(e2e);
    }

    @Test
    void unauthenticatedEncryptedRequestGetsAnEncrypted401WithCorsHeaders() throws Exception {
        var request = fx.encrypted("GET", "/system/user/list", null, null);
        request.addHeader("Origin", "http://localhost:5173");
        var response = new MockHttpServletResponse();
        var terminal = new MockFilterChain();

        chain().doFilter(request, response, terminal);

        assertThat(terminal.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("http://localhost:5173");
        assertThat(response.getHeader("Access-Control-Expose-Headers")).contains("X-E2E");
        assertThat(fx.decrypt(response, E2eFixture.nonceOf(request))).contains("\"code\":" + ResultCode.UNAUTHORIZED.getCode());
    }

    @Test
    void unencryptedProtectedRequestIsRefusedBeforeAuthentication() throws Exception {
        var response = new MockHttpServletResponse();
        var terminal = new MockFilterChain();

        chain().doFilter(new MockHttpServletRequest("POST", "/auth/login"), response, terminal);

        assertThat(terminal.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("\"code\":" + ResultCode.E2E_REQUIRED.getCode());
    }

    @Test
    void handshakeIsAnonymousAndPlaintext() throws Exception {
        var request = new MockHttpServletRequest("POST", "/crypto/handshake");
        request.setServletPath("/crypto/handshake");
        request.setContentType("application/json");
        request.setContent("{\"v\":1,\"clientPub\":\"x\"}".getBytes());
        var response = new MockHttpServletResponse();
        var terminal = new MockFilterChain();

        chain().doFilter(request, response, terminal);

        assertThat(terminal.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("X-E2E")).isNull();
    }

    /** 回归：默认 StrictHttpFirewall 先拒绝 `..;` 路径，不会以明文到达下游。 */
    @Test
    void pathParameterTraversalIsRefusedByTheChain() throws Exception {
        var response = new MockHttpServletResponse();
        var terminal = new MockFilterChain();

        chain().doFilter(traversal(), response, terminal);

        assertThat(terminal.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(400);
    }

    /** 回归：即使防火墙被放宽，E2E 过滤器也独立拒绝非规范 URI，不会按 /crypto/** 白名单明文放行。 */
    @Test
    void pathParameterTraversalIsRefusedEvenWithARelaxedFirewall() throws Exception {
        context.getBean(FilterChainProxy.class).setFirewall(new HttpFirewall() {
            @Override
            public FirewalledRequest getFirewalledRequest(HttpServletRequest request) {
                return new FirewalledRequest(request) {
                    @Override
                    public void reset() {
                    }
                };
            }

            @Override
            public HttpServletResponse getFirewalledResponse(HttpServletResponse response) {
                return response;
            }
        });
        var response = new MockHttpServletResponse();
        var terminal = new MockFilterChain();

        chain().doFilter(traversal(), response, terminal);

        assertThat(terminal.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getHeader("X-E2E")).isNull();
        assertThat(response.getContentAsString()).contains("\"code\":" + ResultCode.E2E_INVALID.getCode());
    }

    /** Tomcat 对 `/crypto/..;/system/user/list` 去掉路径参数并规范化后路由到 /system/user/list。 */
    private static MockHttpServletRequest traversal() {
        var request = new MockHttpServletRequest("GET", "/crypto/..;/system/user/list");
        request.setServletPath("/system/user/list");
        return request;
    }

    private Filter chain() {
        return context.getBean("springSecurityFilterChain", Filter.class);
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
