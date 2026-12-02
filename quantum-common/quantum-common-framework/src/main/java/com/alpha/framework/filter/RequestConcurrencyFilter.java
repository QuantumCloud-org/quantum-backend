package com.alpha.framework.filter;

import com.alpha.framework.config.RequestConcurrencyProperties;
import com.alpha.framework.entity.Result;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.util.ServletJsonWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 请求并发闸门（紧随 TraceFilter，位于安全过滤链之前）。
 * <p>
 * 虚拟线程下请求数不再受 Tomcat 线程池约束，突发流量会全部压到固定大小的连接池上并在其超时后报 500。
 * 这里用公平信号量恢复排队：超出上限的请求在虚拟线程上廉价阻塞等待，超时返回 503；健康检查不经闸门。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RequestConcurrencyFilter extends OncePerRequestFilter {

    private static final String HEALTH_PATH = "/actuator/health";

    private static final String BUSY_MESSAGE = "服务繁忙，请稍后重试";

    private final Semaphore permits;

    private final Duration acquireTimeout;

    private final ServletJsonWriter jsonWriter;

    public RequestConcurrencyFilter(RequestConcurrencyProperties properties, ServletJsonWriter jsonWriter) {
        this.permits = new Semaphore(properties.getMax(), true);
        this.acquireTimeout = properties.getAcquireTimeout();
        this.jsonWriter = jsonWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals(HEALTH_PATH) || path.startsWith(HEALTH_PATH + "/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!acquire()) {
            log.warn("请求排队超时，返回 503 | uri={}", request.getRequestURI());
            jsonWriter.write(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                    Result.fail(ResultCode.SERVICE_UNAVAILABLE, BUSY_MESSAGE));
            return;
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            permits.release();
        }
    }

    private boolean acquire() {
        try {
            return permits.tryAcquire(acquireTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
