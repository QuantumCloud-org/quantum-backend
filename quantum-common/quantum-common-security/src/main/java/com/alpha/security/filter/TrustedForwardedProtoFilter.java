package com.alpha.security.filter;

import com.alpha.framework.config.TrustedProxyProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 只采信受信代理（security.trusted-proxies）转发的 X-Forwarded-Proto，据此还原 scheme / isSecure，
 * 使 TLS 在反代终止时 Spring Security 仍按 isSecure 下发 HSTS。
 * <p>
 * 不用 server.request.header.forwarded.strategy=framework：ForwardedHeaderFilter 不区分来源、无条件采信转发头，
 * 且会用 X-Forwarded-For 最左值改写 remoteAddr 并移除该头，使 {@code IpUtil} 的受信代理链解析失效、客户端 IP 可被伪造。
 * 这里不改写 remoteAddr 与 X-Forwarded-For，客户端 IP 仍只由 {@code IpUtil} 解析。
 */
public class TrustedForwardedProtoFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Forwarded-Proto";

    static final String PORT_HEADER = "X-Forwarded-Port";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String proto = request.getHeader(HEADER);
        if (proto == null || !TrustedProxyProperties.isTrusted(request.getRemoteAddr())) {
            filterChain.doFilter(request, response);
            return;
        }
        boolean secure = "https".equalsIgnoreCase(proto.strip());
        String forwardedPort = request.getHeader(PORT_HEADER);
        int port = forwardedPort != null ? Integer.parseInt(forwardedPort.strip()) : secure ? 443 : 80;
        filterChain.doFilter(new ForwardedProtoRequest(request, secure, port), response);
    }

    /** scheme / port 与 getRequestURL 保持一致，避免基于请求 URL 生成的回调、重定向地址仍是 http 或容器内端口。 */
    private static final class ForwardedProtoRequest extends HttpServletRequestWrapper {

        private final boolean secure;

        private final int port;

        ForwardedProtoRequest(HttpServletRequest request, boolean secure, int port) {
            super(request);
            this.secure = secure;
            this.port = port;
        }

        @Override
        public boolean isSecure() {
            return secure;
        }

        @Override
        public String getScheme() {
            return secure ? "https" : "http";
        }

        @Override
        public int getServerPort() {
            return port;
        }

        @Override
        public StringBuffer getRequestURL() {
            StringBuffer url = new StringBuffer(getScheme()).append("://").append(getServerName());
            if (port != (secure ? 443 : 80)) {
                url.append(':').append(port);
            }
            return url.append(getRequestURI());
        }
    }
}
