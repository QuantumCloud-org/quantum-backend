package com.alpha.mcp.config;

import com.alpha.framework.config.JacksonConfig;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.util.ServletJsonWriter;
import com.alpha.mcp.oauth.OAuthAccessToken;
import com.alpha.mcp.oauth.OAuthTokenService;
import com.alpha.mcp.security.OAuthBearerAuthenticationFilter;
import com.alpha.security.filter.TokenAuthenticationFilter;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * MCP 独立过滤链与主链一致地拦截须先改密的用户（be-13 PASSWORD_CHANGE_REQUIRED）。
 */
class McpSecurityConfigTest {

    private static final OAuthTokenService TOKENS = mock(OAuthTokenService.class);

    private AnnotationConfigWebApplicationContext context;

    @BeforeEach
    void start() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("test", Map.of("ai.mcp.enabled", "true")));
        context.register(Beans.class, McpSecurityConfig.class);
        context.refresh();
    }

    @AfterEach
    void stop() {
        context.close();
        UserContext.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void mcpRequestOfAUserWhoMustChangeTheirPasswordIsRejected() throws Exception {
        authenticateAs(user(true));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        mcpChain().doFilter(mcpRequest(), response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString())
                .contains("\"code\":" + ResultCode.PASSWORD_CHANGE_REQUIRED.getCode());
    }

    @Test
    void mcpRequestOfAUserWithAChangedPasswordPassesThrough() throws Exception {
        authenticateAs(user(false));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        mcpChain().doFilter(mcpRequest(), response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    private Filter mcpChain() {
        return context.getBean("springSecurityFilterChain", Filter.class);
    }

    private static MockHttpServletRequest mcpRequest() {
        var request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Authorization", "Bearer mcp-access-token");
        return request;
    }

    private static void authenticateAs(LoginUser user) {
        var token = new OAuthAccessToken().setUserId(user.getUserId()).setClientId("quantum-local-agent");
        when(TOKENS.validateAccessToken(any(), any())).thenReturn(new OAuthTokenService.ValidatedAccessToken(token, user));
    }

    private static LoginUser user(boolean pwdResetRequired) {
        return new LoginUser().setUserId(2L).setUsername("alice").setStatus(1)
                .setPermissions(Set.of("system:user:list")).setPwdResetRequired(pwdResetRequired);
    }

    @Configuration
    @EnableWebSecurity
    static class Beans {

        @Bean
        ServletJsonWriter servletJsonWriter() {
            return new ServletJsonWriter(new JacksonConfig().jsonMapper());
        }

        @Bean
        OAuthBearerAuthenticationFilter oAuthBearerAuthenticationFilter(ServletJsonWriter jsonWriter) {
            var properties = new McpProperties();
            properties.setEnabled(true);
            return new OAuthBearerAuthenticationFilter(TOKENS, properties, jsonWriter);
        }

        /**
         * 会话令牌过滤器对 MCP 请求不生效，这里只透传
         */
        @Bean
        TokenAuthenticationFilter tokenAuthenticationFilter() throws Exception {
            var filter = mock(TokenAuthenticationFilter.class);
            doAnswer(call -> {
                call.<FilterChain>getArgument(2).doFilter(call.<ServletRequest>getArgument(0), call.<ServletResponse>getArgument(1));
                return null;
            }).when(filter).doFilter(any(), any(), any());
            return filter;
        }
    }
}
