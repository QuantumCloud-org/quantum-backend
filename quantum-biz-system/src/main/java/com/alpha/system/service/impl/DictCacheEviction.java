package com.alpha.system.service.impl;

import com.alpha.cache.constant.CacheKeyConstant;
import org.springframework.cache.CacheManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 字典缓存在事务提交后清除。
 * <p>
 * {@code @CacheEvict} 与 {@code @Transactional} 的执行顺序不确定，提交前清掉缓存时，
 * 并发读会把尚未提交前的旧值重新回填并保留整个 TTL。
 */
final class DictCacheEviction {

    private DictCacheEviction() {
    }

    static void evictAfterCommit(CacheManager cacheManager, String... dictTypes) {
        afterCommit(() -> {
            var cache = cacheManager.getCache(CacheKeyConstant.SYS_DICT);
            for (String dictType : dictTypes) {
                cache.evict(dictType);
            }
        });
    }

    static void clearAfterCommit(CacheManager cacheManager) {
        afterCommit(() -> cacheManager.getCache(CacheKeyConstant.SYS_DICT).clear());
    }

    private static void afterCommit(Runnable eviction) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                eviction.run();
            }
        });
    }
}
