package com.alpha.cache.constant;

/**
 * 缓存 key 唯一注册表
 * <p>
 * 格式 {@code quantum:{模块}:{实体}[:{id}]}；所有 Redis / Caffeine key 前缀只在这里定义。
 */
public final class CacheKeyConstant {

    private CacheKeyConstant() {
    }

    // ==================== 认证 ====================

    public static final String AUTH_CAPTCHA = "quantum:auth:captcha:";
    public static final String AUTH_LOGIN_FAIL = "quantum:auth:login-fail:";
    public static final String AUTH_SESSION_GENERATION = "quantum:auth:session-generation:";

    /**
     * Token 缓存前缀
     */
    public static final String AUTH_ACCESS_TOKEN = "quantum:auth:access-token:";
    public static final String AUTH_WEB_SESSION = "quantum:auth:web-session:";
    public static final String AUTH_ACCESS_SESSION = "quantum:auth:access-session:";

    /**
     * 用户 Token 映射前缀
     */
    public static final String AUTH_USER_TOKENS = "quantum:auth:user-tokens:";

    /**
     * 在线用户 Token 索引集合
     */
    public static final String AUTH_ONLINE_TOKENS = "quantum:auth:online-tokens";

    // ==================== 安全过滤 ====================

    public static final String SECURITY_RATE_LIMIT = "quantum:security:rate-limit:";
    public static final String SECURITY_REPEAT_SUBMIT = "quantum:security:repeat-submit:";

    // ==================== 端到端加密 ====================

    /** 握手协商的会话密钥：{kid} → key 与绑定设备 */
    public static final String CRYPTO_SESSION = "quantum:crypto:session:";
    /** 已用 nonce：{kid}:{nonce} */
    public static final String CRYPTO_NONCE = "quantum:crypto:nonce:";
    /** 握手按 IP 限流 */
    public static final String CRYPTO_HANDSHAKE_RATE = "quantum:crypto:handshake-rate:";

    // ==================== MCP OAuth ====================

    public static final String OAUTH_CODE = "quantum:oauth:code:";
    public static final String OAUTH_ACCESS = "quantum:oauth:access:";
    public static final String OAUTH_REFRESH = "quantum:oauth:refresh:";
    public static final String OAUTH_REFRESH_USED = "quantum:oauth:refresh-used:";
    public static final String OAUTH_USER_REFRESH = "quantum:oauth:user-refresh:";

    // ==================== Spring Cache ====================

    /**
     * 字典缓存名（Spring Cache name，Redis 前缀见 {@link #springCachePrefix(String)}）
     */
    public static final String SYS_DICT = "sys:dict";

    /**
     * 多级缓存击穿保护锁前缀（后接完整 Redis key）
     */
    public static final String CACHE_LOCK = "quantum:lock:";

    /**
     * 日志保留期清理的分布式锁，多实例只由一个实例执行
     */
    public static final String LOG_RETENTION_LOCK = "quantum:job-lock:log-retention";

    /**
     * Pub/Sub 同步 Topic
     */
    public static final String CACHE_SYNC_TOPIC = "quantum:pubsub:cache-sync";

    /**
     * Spring Cache 在 Redis 中的 key 前缀：{@code quantum:cache:{cacheName}:}
     */
    public static String springCachePrefix(String cacheName) {
        return "quantum:cache:" + cacheName + ":";
    }

    /**
     * 多级缓存击穿保护锁 key：去掉缓存 key 自带的 {@code quantum:}，保证只有一层命名空间
     */
    public static String cacheLockKey(String cacheKey) {
        return CACHE_LOCK + cacheKey.substring("quantum:".length());
    }
}
