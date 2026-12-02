package com.alpha.cache.config;

import com.alpha.cache.util.CacheClient;
import com.alpha.cache.util.LocalCacheClient;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 本地缓存配置（{@code cache.mode=local}）
 * <p>
 * 激活条件：配置 {@code cache.mode=local}，通常用于无 Redis 的开发/测试环境。
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "cache.mode", havingValue = "local")
public class LocalCacheConfig {

    @Bean
    public CacheClient cacheClient(CacheProperties properties) {
        log.info("缓存模式: LOCAL (Caffeine-only)，无需 Redis");
        return new LocalCacheClient(properties.getLocal());
    }

    /**
     * 纯 Caffeine CacheManager，支持 {@code @Cacheable} 等 Spring Cache 注解；容量与过期取 cache.caches / cache.defaults。
     */
    @Bean
    public CacheManager cacheManager(CacheProperties properties) {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setAllowNullValues(false);
        properties.namedCaches().forEach(name -> {
            CacheProperties.Spec spec = properties.spec(name);
            manager.registerCustomCache(name, Caffeine.newBuilder()
                    .maximumSize(spec.getMaxSize())
                    .expireAfterWrite(spec.getLocalTtl())
                    .recordStats()
                    .build());
        });
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(properties.getDefaults().getMaxSize())
                .expireAfterWrite(properties.getDefaults().getLocalTtl()));
        return manager;
    }
}
