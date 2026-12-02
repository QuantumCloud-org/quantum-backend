package com.alpha.cache.config;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.RedisUtil;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.redisson.api.RLock;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.codec.TypedJsonJacksonCodec;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.AbstractValueAdaptingCache;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

import java.time.Duration;
import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;

/**
 * 多级缓存配置（L1 Caffeine + L2 Redis + Pub/Sub 同步）
 * <p>
 * 使用方式：
 * - @Cacheable(cacheNames = "user", key = "#id")  // 自动多级缓存
 * - @CacheEvict(cacheNames = "user", key = "#id") // 自动同步清除
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "cache.mode", havingValue = "redis", matchIfMissing = true)
@DependsOn("redisson")
public class MultiLevelCacheConfig {

    private static final TypedJsonJacksonCodec SYNC_CODEC = new TypedJsonJacksonCodec(SyncMessage.class);

    @Bean
    public CacheManager cacheManager(RedisUtil redisUtil, RedissonClient redissonClient, CacheProperties properties) {
        return new MultiLevelCacheManager(redisUtil, redissonClient, properties);
    }

    /**
     * 缓存同步消息
     */
    public record SyncMessage(String instanceId, String cacheName, String key, boolean clearAll) {
    }

    /**
     * 多级缓存管理器
     */
    public static class MultiLevelCacheManager implements CacheManager {

        private final String instanceId;
        private final ConcurrentMap<String, MultiLevelCache> caches = new ConcurrentHashMap<>();
        private final RedisUtil redisUtil;
        private final RedissonClient redissonClient;
        private final RTopic syncTopic;
        private final CacheProperties properties;

        public MultiLevelCacheManager(RedisUtil redisUtil, RedissonClient redissonClient, CacheProperties properties) {
            this.instanceId = UUID.randomUUID().toString().substring(0, 8);
            this.properties = properties;
            this.redisUtil = redisUtil;
            this.redissonClient = redissonClient;
            this.syncTopic = redissonClient.getTopic(CacheKeyConstant.CACHE_SYNC_TOPIC, SYNC_CODEC);
            subscribeSyncMessage();
        }

        @Override
        public org.springframework.cache.Cache getCache(@NonNull String name) {
            return caches.computeIfAbsent(name, n ->
                    new MultiLevelCache(n, properties.spec(n), redisUtil, redissonClient, instanceId, syncTopic));
        }

        @Override
        @NonNull
        public Collection<String> getCacheNames() {
            return caches.keySet();
        }

        /**
         * 订阅缓存同步消息
         */
        private void subscribeSyncMessage() {
            syncTopic.addListener(SyncMessage.class, (channel, msg) -> {
                // 忽略自己发送的消息
                if (instanceId.equals(msg.instanceId())) {
                    return;
                }

                MultiLevelCache cache = caches.get(msg.cacheName());
                if (cache != null) {
                    if (msg.clearAll()) {
                        cache.getLocalCache().invalidateAll();
                    } else {
                        cache.getLocalCache().invalidate(msg.key());
                    }
                    log.debug("同步清除本地缓存: {} -> {}", msg.cacheName(), msg.key());
                }
            });
            log.info("缓存同步订阅完成, topic={}, instanceId={}", CacheKeyConstant.CACHE_SYNC_TOPIC, instanceId);
        }
    }

    /**
     * 多级缓存实现（静态内部类，避免持有外部类引用）
     */
    @Getter
    public static class MultiLevelCache extends AbstractValueAdaptingCache {

        /**
         * 缓存空值哨兵，序列化稳定：经 Redis 序列化/反序列化后仍可通过 equals() 识别
         */
        private static final class NullSentinel implements java.io.Serializable {
            private static final long serialVersionUID = 1L;
            @Override public boolean equals(Object o) { return o instanceof NullSentinel; }
            @Override public int hashCode() { return 0; }
            @Override public String toString() { return "NullSentinel"; }
        }

        private static final NullSentinel NULL_PLACEHOLDER = new NullSentinel();

        private final String name;
        private final String instanceId;
        private final String keyPrefix;
        private final Cache<Object, Object> localCache;
        private final RedisUtil redis;
        private final RedissonClient redissonClient;
        private final RTopic syncTopic;
        private final Duration redisTtl;

        public MultiLevelCache(String name, CacheProperties.Spec spec, RedisUtil redis, RedissonClient redissonClient,
                               String instanceId, RTopic syncTopic) {
            super(false);
            this.name = name;
            this.redisTtl = spec.getRedisTtl();
            this.redis = redis;
            this.redissonClient = redissonClient;
            this.syncTopic = syncTopic;
            this.instanceId = instanceId;
            this.keyPrefix = CacheKeyConstant.springCachePrefix(name);
            this.localCache = Caffeine.newBuilder()
                    .maximumSize(spec.getMaxSize())
                    .expireAfterWrite(spec.getLocalTtl())
                    .recordStats()
                    .build();
        }

        @Override
        protected Object lookup(@NonNull Object key) {
            // L1: Caffeine
            Object value = localCache.getIfPresent(key);
            if (value != null) {
                log.trace("L1 命中: {} -> {}", name, key);
                return NULL_PLACEHOLDER.equals(value) ? null : value;
            }

            // L2: Redis
            value = redis.get(keyPrefix + key);
            if (value != null) {
                log.trace("L2 命中: {} -> {}", name, key);
                localCache.put(key, value);
                return NULL_PLACEHOLDER.equals(value) ? null : value;
            }

            return null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T get(@NonNull Object key, @NonNull Callable<T> valueLoader) {
            // L1 检查
            Object value = localCache.getIfPresent(key);
            if (value != null) {
                return NULL_PLACEHOLDER.equals(value) ? null : (T) value;
            }

            // L2 检查
            String redisKey = keyPrefix + key;
            value = redis.get(redisKey);
            if (value != null) {
                localCache.put(key, value);
                return NULL_PLACEHOLDER.equals(value) ? null : (T) value;
            }

            // 缓存击穿保护：分布式锁
            String lockKey = CacheKeyConstant.cacheLockKey(redisKey);
            RLock lock = redissonClient.getLock(lockKey);

            try {
                // 尝试获取锁，最多等待 3 秒
                if (lock.tryLock(3, 10, TimeUnit.SECONDS)) {
                    try {
                        // Double Check
                        value = redis.get(redisKey);
                        if (value != null) {
                            localCache.put(key, value);
                            return NULL_PLACEHOLDER.equals(value) ? null : (T) value;
                        }

                        // 加载数据
                        T loaded = valueLoader.call();
                        if (loaded != null) {
                            redis.set(redisKey, loaded, redisTtl);
                            localCache.put(key, loaded);
                        } else {
                            // 缓存穿透保护：缓存空值
                            redis.set(redisKey, NULL_PLACEHOLDER, Duration.ofMinutes(1));
                            localCache.put(key, NULL_PLACEHOLDER);
                        }
                        return loaded;
                    } finally {
                        if (lock.isHeldByCurrentThread()) {
                            lock.unlock();
                        }
                    }
                } else {
                    // 获取锁失败，直接查询（降级）
                    return valueLoader.call();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ValueRetrievalException(key, valueLoader, e);
            } catch (Exception e) {
                throw new ValueRetrievalException(key, valueLoader, e);
            }
        }

        @Override
        public void put(@NonNull Object key, Object value) {
            if (value == null) {
                evict(key);
                return;
            }
            localCache.put(key, value);
            redis.set(keyPrefix + key, value, redisTtl);
            publishSync(key, false);
        }

        @Override
        public void evict(@NonNull Object key) {
            localCache.invalidate(key);
            redis.delete(keyPrefix + key);
            publishSync(key, false);
        }

        @Override
        public void clear() {
            localCache.invalidateAll();
            redis.deleteKeysByPattern(keyPrefix + "*");
            publishSync(null, true);
        }

        @Override
        @NonNull
        public String getName() {
            return name;
        }

        @Override
        @NonNull
        public Object getNativeCache() {
            return this;
        }

        /**
         * 发布缓存同步消息
         */
        private void publishSync(Object key, boolean clearAll) {
            // 异步发布，不阻塞主流程
            syncTopic.publishAsync(new SyncMessage(instanceId, name, key == null ? null : key.toString(), clearAll))
                    .whenComplete((count, error) -> {
                        if (error != null) {
                            log.warn("同步缓存失效消息失败 | name={}", name, error);
                        }
                    });
        }
    }
}
