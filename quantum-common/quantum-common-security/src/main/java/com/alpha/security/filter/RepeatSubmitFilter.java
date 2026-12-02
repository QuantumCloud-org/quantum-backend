package com.alpha.security.filter;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.CacheClient;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.Result;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.util.ServletJsonWriter;
import com.alpha.security.config.SecurityProperties;
import com.alpha.security.wrapper.SecurityRequestWrapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 防重复提交过滤器
 * <p>
 * 仅在 Security 过滤链内执行（RequestWrapperFilter 之后，此时请求已被包装为
 * SecurityRequestWrapper，body MD5 参与重复判定）。Servlet 容器级自动注册已在
 * SecurityConfig 中通过 FilterRegistrationBean 禁用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "security", name = "repeat-submit-enabled", havingValue = "true", matchIfMissing = true)
public class RepeatSubmitFilter extends OncePerRequestFilter {

    private static final PathPatternRequestMatcher REFRESH = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/auth/refresh");
    private static final String REPEAT_SUBMIT_KEY = CacheKeyConstant.SECURITY_REPEAT_SUBMIT;

    private final CacheClient cacheClient;
    private final ServletJsonWriter jsonWriter;
    private final SecurityProperties securityProperties;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        // 生成请求唯一标识
        String key = generateKey(request);

        boolean isRepeat = !cacheClient.setIfAbsent(key, "1", Duration.ofSeconds(securityProperties.getRepeatSubmitInterval()));

        if (isRepeat) {
            log.warn("重复提交 | URI: {} | User: {} | IP: {}", request.getRequestURI(), UserContext.getUserId(), UserContext.getIp());
            responseError(response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * 生成请求唯一 Key（包含 Body MD5）
     */
    private String generateKey(HttpServletRequest request) {
        StringBuilder sb = new StringBuilder();

        // 1. URI
        sb.append(request.getRequestURI());
        sb.append(":");

        // 2. 用户标识（优先用户ID，否则用 IP）
        Long userId = UserContext.getUserId();
        if (userId != null) {
            sb.append("u:").append(userId);
        } else {
            sb.append("ip:").append(UserContext.getIp());
        }
        sb.append(":");

        // 3. 请求参数
        String queryString = request.getQueryString();
        if (StringUtils.hasText(queryString)) {
            sb.append(md5Hex(queryString));
        }

        // 4. 请求体 (非 JSON 请求 getBodyString 可能返回 null)
        if (request instanceof SecurityRequestWrapper wrapper) {
            String bodyString = wrapper.getBodyString();
            if (StringUtils.hasText(bodyString)) {
                byte[] body = bodyString.getBytes();
                sb.append(":").append(DigestUtils.md5DigestAsHex(body));
            }
        }

        return REPEAT_SUBMIT_KEY + md5Hex(sb.toString());
    }

    private static String md5Hex(String value) {
        return DigestUtils.md5DigestAsHex(value.getBytes(StandardCharsets.UTF_8));
    }

    private void responseError(HttpServletResponse response) throws IOException {
        jsonWriter.write(response, ResultCode.DUPLICATE_REQUEST.getCode(), Result.fail(ResultCode.DUPLICATE_REQUEST));
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String method = request.getMethod();
        // GET 和 OPTIONS 不过滤
        return HttpMethod.GET.name().equals(method) || HttpMethod.OPTIONS.name().equals(method) || REFRESH.matches(request);
    }
}
