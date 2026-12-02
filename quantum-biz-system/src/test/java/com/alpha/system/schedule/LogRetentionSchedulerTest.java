package com.alpha.system.schedule;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.logging.properties.OperLogProperties;
import com.alpha.logging.service.ISysOperLogService;
import com.alpha.system.service.ISysLoginLogService;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 多实例下保留期清理只由拿到分布式锁的实例执行。
 */
class LogRetentionSchedulerTest {

    private final OperLogProperties properties = new OperLogProperties();
    private final ISysOperLogService operLogs = mock(ISysOperLogService.class);
    private final ISysLoginLogService loginLogs = mock(ISysLoginLogService.class);
    private final RedissonClient redisson = mock(RedissonClient.class);
    private final RLock lock = mock(RLock.class);
    private final LogRetentionScheduler scheduler = new LogRetentionScheduler(properties, operLogs, loginLogs, provider(redisson));

    @Test
    void runsBothCleanupsWhileHoldingTheLock() {
        when(redisson.getLock(CacheKeyConstant.LOG_RETENTION_LOCK)).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        scheduler.cleanExpiredLogs();

        var order = inOrder(lock, operLogs, loginLogs);
        order.verify(lock).tryLock();
        order.verify(operLogs).deleteOperLogByDays(properties.getRetentionDays());
        order.verify(loginLogs).cleanExpiredLogs(properties.getLoginLogRetentionDays());
        order.verify(lock).unlock();
    }

    @Test
    void localModeWithoutRedissonCleansWithoutALock() {
        var local = new LogRetentionScheduler(properties, operLogs, loginLogs, provider(null));

        local.cleanExpiredLogs();

        verify(operLogs).deleteOperLogByDays(properties.getRetentionDays());
        verify(loginLogs).cleanExpiredLogs(properties.getLoginLogRetentionDays());
    }

    @Test
    void contextStartsInLocalCacheModeWithoutRedisson() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withPropertyValues("cache.mode=local")
                .withBean("operLogProperties", OperLogProperties.class, () -> properties)
                .withBean(ISysOperLogService.class, () -> operLogs)
                .withBean(ISysLoginLogService.class, () -> loginLogs)
                .withUserConfiguration(LogRetentionScheduler.class)
                .run(context -> {
                    org.assertj.core.api.Assertions.assertThat(context).hasNotFailed();
                    org.assertj.core.api.Assertions.assertThat(context).doesNotHaveBean(RedissonClient.class);
                    context.getBean(LogRetentionScheduler.class).cleanExpiredLogs();
                });
        verify(operLogs).deleteOperLogByDays(properties.getRetentionDays());
    }

    @SuppressWarnings("unchecked")
    private static org.springframework.beans.factory.ObjectProvider<RedissonClient> provider(RedissonClient client) {
        var provider = mock(org.springframework.beans.factory.ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(client);
        return provider;
    }

    @Test
    void skipsWhenAnotherInstanceHoldsTheLock() {
        when(redisson.getLock(CacheKeyConstant.LOG_RETENTION_LOCK)).thenReturn(lock);
        when(lock.tryLock()).thenReturn(false);

        scheduler.cleanExpiredLogs();

        verify(operLogs, never()).deleteOperLogByDays(anyInt());
        verify(loginLogs, never()).cleanExpiredLogs(anyInt());
        verify(lock, never()).unlock();
    }
}
