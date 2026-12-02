package com.alpha.security.config;

import com.alpha.security.crypto.E2eCryptoFilter;
import com.alpha.security.crypto.E2eCryptoService;
import com.alpha.security.crypto.E2eProperties;
import com.alpha.security.filter.PasswordChangeRequiredFilter;
import com.alpha.security.filter.RateLimitFilter;
import com.alpha.security.filter.RepeatSubmitFilter;
import com.alpha.security.filter.RequestWrapperFilter;
import com.alpha.security.filter.TokenAuthenticationFilter;
import com.alpha.security.filter.TrustedForwardedProtoFilter;
import com.alpha.security.handler.AccessDeniedHandlerImpl;
import com.alpha.security.handler.AuthenticationEntryPointImpl;
import com.alpha.security.handler.LogoutSuccessHandlerImpl;
import com.alpha.security.token.TokenService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import com.alpha.security.util.BcryptPasswords;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.ObjectMapper;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Spring Security 核心配置
 */
@Slf4j
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final BCryptPasswordEncoder BCRYPT = new BCryptPasswordEncoder();

    private final SecurityProperties securityProperties;
    private final TokenService tokenService;
    private final AuthenticationEntryPointImpl authenticationEntryPoint;
    private final AccessDeniedHandlerImpl accessDeniedHandler;
    private final LogoutSuccessHandlerImpl logoutSuccessHandler;
    private final RepeatSubmitFilter repeatSubmitFilter;
    private final RateLimitFilter rateLimitFilter;

    public SecurityConfig(
            SecurityProperties securityProperties,
            TokenService tokenService,
            AuthenticationEntryPointImpl authenticationEntryPoint,
            AccessDeniedHandlerImpl accessDeniedHandler,
            LogoutSuccessHandlerImpl logoutSuccessHandler,
            RepeatSubmitFilter repeatSubmitFilter,
            RateLimitFilter rateLimitFilter) {
        this.securityProperties = securityProperties;
        this.tokenService = tokenService;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
        this.logoutSuccessHandler = logoutSuccessHandler;
        this.repeatSubmitFilter = repeatSubmitFilter;
        this.rateLimitFilter = rateLimitFilter;
    }

    /**
     * 密码编码器
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", BCRYPT));
    }

    /**
     * 认证管理器
     */
    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder,
                                                       UserDetailsPasswordService passwordUpdater) {
        var provider = new DaoAuthenticationProvider(userDetailsService) {
            @Override
            protected void additionalAuthenticationChecks(UserDetails user, UsernamePasswordAuthenticationToken authentication) {
                Object credentials = authentication.getCredentials();
                if (!(credentials instanceof String raw) || !BcryptPasswords.withinByteLimit(raw)) {
                    throw new BadCredentialsException("Bad credentials");
                }
                try {
                    if (!BcryptPasswords.isLegacy(user.getPassword())) {
                        super.additionalAuthenticationChecks(user, authentication);
                    } else if (!BCRYPT.matches(user.getUsername() + raw, user.getPassword())) {
                        throw new BadCredentialsException("Bad credentials");
                    }
                } catch (IllegalArgumentException e) {
                    throw new BadCredentialsException("Bad credentials");
                }
            }
        };
        provider.setPasswordEncoder(passwordEncoder);
        provider.setUserDetailsPasswordService(passwordUpdater);
        return new ProviderManager(provider);
    }

    @Bean
    public TokenAuthenticationFilter tokenAuthenticationFilter() {
        return new TokenAuthenticationFilter(tokenService, securityProperties);
    }

    @Bean
    public RequestWrapperFilter requestWrapperFilter(com.alpha.framework.util.ServletJsonWriter writer) {
        return new RequestWrapperFilter(securityProperties, writer);
    }

    @Bean
    public E2eCryptoFilter e2eCryptoFilter(E2eCryptoService cryptoService, E2eProperties e2eProperties,
                                           com.alpha.framework.util.ServletJsonWriter writer, ObjectMapper mapper) {
        return new E2eCryptoFilter(cryptoService, e2eProperties, securityProperties, writer, mapper);
    }

    @Bean
    public TrustedForwardedProtoFilter trustedForwardedProtoFilter() {
        return new TrustedForwardedProtoFilter();
    }

    /** 受信代理的 X-Forwarded-Proto 须在所有 Security 过滤链（含 MCP 链）之前还原，HSTS 才能按 isSecure 下发。 */
    @Bean
    public FilterRegistrationBean<TrustedForwardedProtoFilter> trustedForwardedProtoFilterRegistration(TrustedForwardedProtoFilter filter) {
        FilterRegistrationBean<TrustedForwardedProtoFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /*
     * 以下四个 FilterRegistrationBean 用于禁用 Servlet 容器对 Filter Bean 的自动注册。
     *
     * 背景：Spring Boot 会把上下文中所有 Filter 类型的 Bean 自动注册为容器级过滤器，
     * 而这四个过滤器同时又被 addFilterBefore/After 加入了 Security 过滤链。
     * 由于它们都继承 OncePerRequestFilter（有 ALREADY_FILTERED 去重），实际会在
     * Servlet 层（认证之前、请求包装之前）先执行一次，链内的那次被跳过，导致：
     *  - RateLimitFilter 拿不到用户信息，限流永远按 IP 计；
     *  - RepeatSubmitFilter 拿不到 SecurityRequestWrapper，body MD5 从未参与 Key，
     *    同一 IP 5 秒内两个不同 POST 会被误判为重复提交。
     * 禁用自动注册后，它们只在 Security 链内按声明顺序执行一次。
     */
    @Bean
    public FilterRegistrationBean<TokenAuthenticationFilter> tokenAuthenticationFilterRegistration(TokenAuthenticationFilter filter) {
        FilterRegistrationBean<TokenAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RequestWrapperFilter> requestWrapperFilterRegistration(RequestWrapperFilter filter) {
        FilterRegistrationBean<RequestWrapperFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /** 端到端加密过滤器同理：只在 Security 链内执行，否则会在 CORS 之前、且在 MCP 链上也执行一次。 */
    @Bean
    public FilterRegistrationBean<E2eCryptoFilter> e2eCryptoFilterRegistration(E2eCryptoFilter filter) {
        FilterRegistrationBean<E2eCryptoFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration() {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(rateLimitFilter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RepeatSubmitFilter> repeatSubmitFilterRegistration() {
        FilterRegistrationBean<RepeatSubmitFilter> registration = new FilterRegistrationBean<>(repeatSubmitFilter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * 安全过滤链
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, RequestWrapperFilter requestWrapper,
                                                   com.alpha.framework.util.ServletJsonWriter jsonWriter,
                                                   E2eCryptoFilter e2eCryptoFilter) throws Exception {
        // 白名单路径
        String[] whitelist = securityProperties.getWhitelist().toArray(new String[0]);

        http
                // CSRF（前后端分离不需要）
                .csrf(AbstractHttpConfigurer::disable)

                // Session（无状态）
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // CORS
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))

                // Headers
                .headers(headers -> headers
                        // 允许 iframe（如需要）
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
                        // HSTS：仅在 isSecure 时下发（TLS 在反代终止时由 TrustedForwardedProtoFilter 还原）
                        .httpStrictTransportSecurity(hsts -> hsts
                                .maxAgeInSeconds(31_536_000)
                                .includeSubDomains(true))
                        // XSS 保护：X-XSS-Protection 已废弃（现代浏览器忽略，旧审计器反而可被利用），不再下发，由 CSP 负责
                        .xssProtection(HeadersConfigurer.XXssConfig::disable)
                        // 跨站只带 origin，不泄露路径与查询参数
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        // 禁用摄像头、麦克风、定位
                        .permissionsPolicyHeader(permissions -> permissions.policy("camera=(), microphone=(), geolocation=()"))
                        // 内容类型嗅探保护
                        .contentTypeOptions(contentType -> {
                        })
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; object-src 'none'; frame-ancestors 'self'")))

                // 异常处理
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))

                // 授权配置
                .authorizeHttpRequests(auth -> auth
                        // 白名单路径
                        .requestMatchers(HttpMethod.POST, "/auth/refresh").permitAll()
                        // 端到端加密握手（匿名）与 dev 签名公钥
                        .requestMatchers(HttpMethod.POST, "/crypto/handshake").permitAll()
                        .requestMatchers(HttpMethod.GET, "/crypto/server-key").permitAll()
                        .requestMatchers(whitelist).permitAll()
                        // 探活端点公开
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        // 其他 actuator 端点仅管理员
                        .requestMatchers("/actuator/**").access((authentication, context) -> {
                            var auth2 = authentication.get();
                            if (auth2 == null || !auth2.isAuthenticated()) {
                                return new org.springframework.security.authorization.AuthorizationDecision(false);
                            }
                            if (auth2.getPrincipal() instanceof com.alpha.framework.entity.LoginUser loginUser) {
                                boolean isAdmin = loginUser.isAdmin();
                                return new org.springframework.security.authorization.AuthorizationDecision(isAdmin);
                            }
                            return new org.springframework.security.authorization.AuthorizationDecision(false);
                        })
                        // 静态资源
                        .requestMatchers(HttpMethod.GET, "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**", "/*.html", "/*.css", "/*.js", "/favicon.ico", "/static/**", "/webjars/**", "/doc.html", "/error").permitAll()
                        // OPTIONS 预检请求
                        .requestMatchers(HttpMethod.OPTIONS).permitAll()
                        // 其他请求需要认证
                        .anyRequest().authenticated())

                // 登出
                .logout(logout -> logout
                        .logoutUrl("/auth/logout")
                        .logoutSuccessHandler(logoutSuccessHandler)
                        .clearAuthentication(true)
                        .invalidateHttpSession(true))

                // 添加自定义过滤器（执行顺序：E2eCrypto → TokenAuth → PasswordChangeRequired → RateLimit → RequestWrapper → RepeatSubmit）
                // 0. E2eCryptoFilter 紧跟 CORS（先于登出、认证与异常处理），其后所有写出都经响应包装加密
                .addFilterAfter(e2eCryptoFilter, CorsFilter.class)
                // 1. TokenAuthenticationFilter 最先执行（认证）
                .addFilterBefore(tokenAuthenticationFilter(), UsernamePasswordAuthenticationFilter.class)
                // 2. PasswordChangeRequiredFilter 在 TokenAuth 之后（须先改密的会话只放行改密相关接口）
                .addFilterAfter(new PasswordChangeRequiredFilter(jsonWriter), TokenAuthenticationFilter.class)
                // 3. RateLimitFilter 在强制改密拦截之后（此时已有用户信息）
                .addFilterAfter(rateLimitFilter, PasswordChangeRequiredFilter.class)
                // 4. RequestWrapperFilter 在 RateLimit 之后（包装请求体，供 RepeatSubmit 读取 body）
                .addFilterAfter(requestWrapper, RateLimitFilter.class)
                // 5. RepeatSubmitFilter 在 RequestWrapper 之后（此时可读取 body MD5）
                .addFilterAfter(repeatSubmitFilter, RequestWrapperFilter.class);

        log.info("【SecurityConfig】配置完成 | 白名单: {}", Arrays.toString(whitelist));

        return http.build();
    }

    /**
     * CORS 配置
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(resolveCorsAllowedOrigins());
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        config.setAllowedHeaders(List.of("*"));
        // 请求头已全部放行（含 X-E2E-Kid/Ts/Nonce/Iv/Ct 与 X-Device-Id）；X-E2E 标记响应已加密，需暴露给前端
        config.setExposedHeaders(Arrays.asList("Authorization", "X-Trace-Id", E2eCryptoFilter.RESPONSE_HEADER));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private List<String> resolveCorsAllowedOrigins() {
        List<String> origins = securityProperties.getCorsAllowedOrigins();
        if (origins == null || origins.isEmpty()) {
            return List.of();
        }
        List<String> normalized = origins.stream()
                .filter(origin -> origin != null && !origin.isBlank())
                .map(String::trim)
                .toList();
        if (normalized.contains("*")) {
            throw new IllegalStateException("CORS wildcard origin cannot be used with credentials enabled");
        }
        return normalized;
    }

}
