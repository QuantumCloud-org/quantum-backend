package com.alpha.cache.config;

import com.alpha.cache.config.MultiLevelCacheConfig.MultiLevelCache;
import com.alpha.cache.config.MultiLevelCacheConfig.MultiLevelCacheManager;
import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.LocalCacheClient;
import com.alpha.cache.util.RedisUtil;
import com.github.benmanes.caffeine.cache.Cache;
import org.junit.jupiter.api.Test;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.codec.TypedJsonJacksonCodec;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 缓存容量与 TTL 来自 cache.*，默认与原常量一致。
 */
class CachePropertiesTest {

    @Test
    void defaultsMatchTheFormerConstants() {
        var properties = new CacheProperties();
        assertThat(properties.spec("user")).isEqualTo(new CacheProperties.Spec(1000, Duration.ofMinutes(10), Duration.ofHours(1)));
        assertThat(properties.spec(CacheKeyConstant.SYS_DICT))
                .isEqualTo(new CacheProperties.Spec(200, Duration.ofMinutes(30), Duration.ofHours(24)));
        var local = properties.getLocal();
        assertThat(local.getMaxSize()).isEqualTo(50_000);
        assertThat(local.getRateLimiterMaxSize()).isEqualTo(50_000);
        assertThat(local.getGenerationMaxSize()).isEqualTo(50_000);
        assertThat(local.getNonceMaxSize()).isEqualTo(2_000_000);
    }

    @Test
    void perCacheOverridesMergeWithTheBuiltInDictionaryEntry() {
        var bound = new Binder(new MapConfigurationPropertySource(Map.of(
                "cache.caches.[user].max-size", "5",
                "cache.caches.[user].local-ttl", "1m",
                "cache.caches.[user].redis-ttl", "2m"))).bind("cache", CacheProperties.class).get();

        assertThat(bound.spec("user")).isEqualTo(new CacheProperties.Spec(5, Duration.ofMinutes(1), Duration.ofMinutes(2)));
        assertThat(bound.spec(CacheKeyConstant.SYS_DICT).getMaxSize()).isEqualTo(200);
    }

    @Test
    void localClientUsesTheConfiguredCaps() {
        var local = new CacheProperties.Local();
        local.setMaxSize(7);
        local.setRateLimiterMaxSize(8);
        local.setGenerationMaxSize(9);
        local.setNonceMaxSize(10);

        var client = new LocalCacheClient(local);

        assertThat(maximum(client, "cache")).isEqualTo(7);
        assertThat(maximum(client, "limiters")).isEqualTo(8);
        assertThat(maximum(client, "sessionGenerations")).isEqualTo(9);
        assertThat(maximum(client, "nonces")).isEqualTo(10);
    }

    @Test
    void localCacheManagerUsesPerCacheSpecs() {
        var properties = new CacheProperties();
        properties.getDefaults().setMaxSize(11);
        properties.getCaches().get(CacheKeyConstant.SYS_DICT).setMaxSize(12);
        var manager = new LocalCacheConfig().cacheManager(properties);

        assertThat(maximum((CaffeineCache) manager.getCache("user"))).isEqualTo(11);
        assertThat(maximum((CaffeineCache) manager.getCache(CacheKeyConstant.SYS_DICT))).isEqualTo(12);
    }

    @Test
    void multiLevelCacheUsesPerCacheSpecs() {
        var properties = new CacheProperties();
        properties.getCaches().get(CacheKeyConstant.SYS_DICT).setMaxSize(13);
        var redisson = mock(RedissonClient.class);
        when(redisson.getTopic(eq(CacheKeyConstant.CACHE_SYNC_TOPIC), any(TypedJsonJacksonCodec.class))).thenReturn(mock(RTopic.class));
        var manager = new MultiLevelCacheManager(mock(RedisUtil.class), redisson, properties);

        var cache = (MultiLevelCache) manager.getCache(CacheKeyConstant.SYS_DICT);

        assertThat(cache.getLocalCache().policy().eviction().orElseThrow().getMaximum()).isEqualTo(13);
    }

    private static long maximum(LocalCacheClient client, String field) {
        Cache<?, ?> cache = (Cache<?, ?>) ReflectionTestUtils.getField(client, field);
        return cache.policy().eviction().orElseThrow().getMaximum();
    }

    private static long maximum(CaffeineCache cache) {
        return cache.getNativeCache().policy().eviction().orElseThrow().getMaximum();
    }
}
