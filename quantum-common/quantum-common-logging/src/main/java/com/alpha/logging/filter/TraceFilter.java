package com.alpha.logging.filter;

import cn.hutool.http.useragent.UserAgent;
import com.alpha.framework.constant.CommonConstants;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.util.IdUtil;
import com.alpha.framework.util.IpUtil;
import com.alpha.framework.util.JsonUtil;
import com.alpha.logging.entity.LogInfo;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * 请求上下文过滤器
 * <p>
 * 职责：
 * 1. 初始化 UserContext
 * 2. 提取请求信息
 * 3. 确保在 finally 记录访问日志中并且彻底清理 ThreadLocal
 * <p>
 * 在安全过滤链之前初始化请求上下文。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class TraceFilter extends OncePerRequestFilter {

    private static final Pattern TRACE_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    private final JsonUtil jsonUtil;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        long startTime = System.currentTimeMillis();

        try {
            String traceId = request.getHeader(CommonConstants.HEADER_TRACE_ID);
            if (traceId == null || !TRACE_ID.matcher(traceId).matches()) {
                traceId = IdUtil.simpleUuid().substring(0, 16);
            }
            UserContext.setTraceId(traceId);

            String ip = IpUtil.getClientIp(request);
            UserContext.setIp(ip);

            String userAgent = request.getHeader("User-Agent");
            UserContext.setUserAgent(userAgent);

            UserContext.setRequestUri(request.getRequestURI());

            MDC.put(CommonConstants.MDC_TRACE_ID, traceId);
            MDC.put(CommonConstants.MDC_IP, ip);
            MDC.put(CommonConstants.MDC_REQUEST_URI, request.getRequestURI());

            response.setHeader(CommonConstants.HEADER_TRACE_ID, traceId);

            filterChain.doFilter(request, response);

        } finally {
            recordAccessLog(request, response, startTime);
            UserContext.clear();
            MDC.clear();
        }
    }

    private void recordAccessLog(HttpServletRequest request, HttpServletResponse response, long startTime) {
        try {
            if (shouldNotFilter(request)) {
                return;
            }
            LogInfo info = buildContextInfo(request, startTime);
            // 打印 JSON 日志 (会被 log4j2 收集到 logs/app.log)
            log.info(jsonUtil.toJson(info));
        } catch (Exception e) {
            log.error("记录访问日志失败", e);
        }
    }

    private LogInfo buildContextInfo(HttpServletRequest request, long startTime) {
        LogInfo info = new LogInfo();

        String traceId = UserContext.getTraceId();
        if (traceId == null || !TRACE_ID.matcher(traceId).matches()) {
            traceId = MDC.get(CommonConstants.MDC_TRACE_ID);
        }
        info.setTraceId(traceId);

        info.setUserId(UserContext.getUserId());
        info.setUsername(UserContext.getUsername());

        info.setIp(UserContext.getIp());
        info.setIpAddress(IpUtil.getCityInfo(UserContext.getIp()));

        String uaString = UserContext.getUserAgent();
        info.setUserAgent(uaString);
        UserAgent ua = UserContext.getParsedUserAgent();
        if (ua != null) {
            info.setDeviceType(ua.getPlatform().getName());
        }

        info.setRequestUri(UserContext.getRequestUri());
        info.setRequestMethod(request.getMethod());
        info.setStartTime(startTime);

        return info;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/static")
                || path.startsWith("/actuator/health")
                || path.endsWith(".ico")
                || path.endsWith(".css")
                || path.endsWith(".js");
    }
}
