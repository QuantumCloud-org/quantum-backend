package com.alpha.security.filter;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.entity.Result;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.util.ServletJsonWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * 强制改密过滤器
 * <p>
 * 仅在 Security 过滤链内执行（TokenAuthenticationFilter 之后）。会话用户的密码由管理员代设
 * （新建/重置/导入/种子账号）时，除改密所需的少数接口外一律返回 PASSWORD_CHANGE_REQUIRED，
 * 统一在此拦截，避免在各 Controller 中散落判断。
 */
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED = Set.of(
            "PUT /system/user/profile/password",
            "POST /auth/logout",
            "GET /auth/info",
            "POST /auth/refresh",
            "GET /auth/captcha");

    private final ServletJsonWriter jsonWriter;

    public PasswordChangeRequiredFilter(ServletJsonWriter jsonWriter) {
        this.jsonWriter = jsonWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        LoginUser user = UserContext.getUser();
        if (user != null && user.isPwdResetRequired() && !ALLOWED.contains(request.getMethod() + " " + path(request))) {
            jsonWriter.write(response, HttpServletResponse.SC_FORBIDDEN, Result.fail(ResultCode.PASSWORD_CHANGE_REQUIRED));
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }
}
