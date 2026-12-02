package com.alpha.security.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.util.ArrayList;
import java.util.List;

/**
 * 安全配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "security")
public class SecurityProperties {

    /**
     * 白名单路径（不需要认证）
     */
    private List<String> whitelist = new ArrayList<>();

    /**
     * 是否启用全局入参 XSS 剥离；默认关闭（D29），依赖前端输出转义与 CSP
     */
    private boolean xssEnabled = false;

    /**
     * XSS 排除路径
     */
    private List<String> xssExcludes = new ArrayList<>();

    /**
     * JSON 请求体上限（明文）；E2E 密文体上限由它推导
     */
    private DataSize maxJsonBody = DataSize.ofMegabytes(2);

    /**
     * 是否启用防重复提交
     */
    private boolean repeatSubmitEnabled = true;

    /**
     * 重复提交间隔（秒）
     */
    private int repeatSubmitInterval = 5;

    /**
     * 是否启用限流
     */
    private boolean rateLimitEnabled = true;

    /**
     * 默认限流（每秒请求数）
     */
    private int defaultRateLimit = 100;

    /**
     * 批量导入用户时的初始密码（需满足密码长度策略，建议部署时覆盖）
     */
    private String initPassword = "Init@12345";

    /**
     * 密码最小长度
     */
    private int passwordMinLength = 8;

    /**
     * 密码最大长度
     */
    private int passwordMaxLength = 20;

    /**
     * CORS 允许的来源
     */
    private List<String> corsAllowedOrigins = List.of("http://localhost:5173");

    /**
     * Refresh Token Cookie 是否设置 Secure 标记（默认开启；浏览器把 http://localhost 视为安全上下文，本地联调不受影响）
     */
    private boolean refreshCookieSecure = true;

    /** Browser-visible path shared by login, logout and refresh. */
    private String refreshCookiePath = "/api/auth";

    /**
     * 登录失败最大次数
     */
    private int maxLoginFailCount = 5;

    /**
     * 是否强制要求验证码
     */
    private boolean captchaRequired = true;

    /**
     * 账号锁定时间（分钟）
     */
    private int lockTime = 15;

    /**
     * 图形验证码
     */
    private Captcha captcha = new Captcha();

    @Data
    public static class Captcha {

        /**
         * 验证码长度
         */
        private int length = 4;

        /**
         * 验证码宽度
         */
        private int width = 120;

        /**
         * 验证码高度
         */
        private int height = 40;

        /**
         * 验证码有效期（秒）
         */
        private int expire = 300;

        /**
         * 干扰线数量
         */
        private int lineCount = 50;
    }
}
