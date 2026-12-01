package com.alpha.security.filter;

import com.alpha.framework.config.JacksonConfig;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.util.ServletJsonWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordChangeRequiredFilterTest {

    private final PasswordChangeRequiredFilter filter =
            new PasswordChangeRequiredFilter(new ServletJsonWriter(new JacksonConfig().jsonMapper()));

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @ParameterizedTest
    @CsvSource({
            "GET, /system/user/list",
            "PUT, /auth/info",
            "POST, /system/user",
            "GET, /system/user/profile/password",
    })
    void flaggedUserIsBlockedOutsideTheAllowlist(String method, String path) throws Exception {
        UserContext.setUser(user(true));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(new MockHttpServletRequest(method, path), response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString())
                .contains("\"code\":" + ResultCode.PASSWORD_CHANGE_REQUIRED.getCode());
        assertThat(ResultCode.PASSWORD_CHANGE_REQUIRED.getCode()).isNotEqualTo(ResultCode.ACCESS_DENIED.getCode());
    }

    @ParameterizedTest
    @CsvSource({
            "PUT, /system/user/profile/password",
            "POST, /auth/logout",
            "GET, /auth/info",
            "POST, /auth/refresh",
            "GET, /auth/captcha",
    })
    void flaggedUserCanStillUseTheAllowlist(String method, String path) throws Exception {
        UserContext.setUser(user(true));
        var chain = new MockFilterChain();

        filter.doFilter(new MockHttpServletRequest(method, path), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void unflaggedOrAnonymousRequestsPassThrough(boolean authenticated) throws Exception {
        if (authenticated) {
            UserContext.setUser(user(false));
        }
        var chain = new MockFilterChain();

        filter.doFilter(new MockHttpServletRequest("GET", "/system/user/list"), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
    }

    private static LoginUser user(boolean pwdResetRequired) {
        return new LoginUser().setUserId(2L).setUsername("alice").setPwdResetRequired(pwdResetRequired);
    }
}
