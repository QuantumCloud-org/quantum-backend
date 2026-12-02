package com.alpha.cache.config;

import com.alpha.cache.constant.CacheKeyConstant;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 缓存容量与过期配置（cache.mode 由各配置类的条件注解读取，不在此绑定）
 */
@Data
@Component
@ConfigurationProperties(prefix = "cache")
public class CacheProperties {

    /**
     * Spring Cache 未单独配置的 cacheName 使用的容量与 TTL
     */
    private Spec defaults = new Spec(1000, Duration.ofMinutes(10), Duration.ofHours(1));

    private static final Map<String, Spec> BUILT_IN = Map.of(
            CacheKeyConstant.SYS_DICT, new Spec(200, Duration.ofMinutes(30), Duration.ofHours(24)));

    /**
     * 按 cacheName 覆盖；含冒号的名字在 YAML 中写作 "[sys:dict]"。
     * 只写部分字段时，其余字段取内置值或 defaults（Map 绑定会新建 Spec，未写字段为空）。
     */
    private Map<String, Spec> caches = new HashMap<>();

    /**
     * cache.mode=local 时 LocalCacheClient 各存储的条目上限
     */
    private Local local = new Local();

    public Spec spec(String cacheName) {
        Spec base = BUILT_IN.getOrDefault(cacheName, defaults);
        Spec override = caches.get(cacheName);
        if (override == null) {
            return base;
        }
        return new Spec(
                override.getMaxSize() > 0 ? override.getMaxSize() : base.getMaxSize(),
                override.getLocalTtl() != null ? override.getLocalTtl() : base.getLocalTtl(),
                override.getRedisTtl() != null ? override.getRedisTtl() : base.getRedisTtl());
    }

    /** 有专属配置的 cacheName：内置条目与 cache.caches 的并集。 */
    public Set<String> namedCaches() {
        Set<String> names = new HashSet<>(BUILT_IN.keySet());
        names.addAll(caches.keySet());
        return names;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Spec {

        /**
         * L1 Caffeine 最大条目数
         */
        private long maxSize;

        /**
         * L1 写入后过期时间
         */
        private Duration localTtl;

        /**
         * L2 Redis 过期时间
         */
        private Duration redisTtl;
    }

    @Data
    public static class Local {

        /**
         * 通用键值缓存条目上限
         */
        private long maxSize = 50_000;

        /**
         * 限流令牌桶条目上限
         */
        private long rateLimiterMaxSize = 50_000;

        /**
         * 会话代际条目上限
         */
        private long generationMaxSize = 50_000;

        /**
         * E2E nonce 条目上限：只作内存兜底，应远高于 TTL 内峰值 nonce 数
         */
        private long nonceMaxSize = 2_000_000;
    }
}
