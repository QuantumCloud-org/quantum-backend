package com.alpha.system.security;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.CacheClient;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import com.alpha.security.config.SecurityProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 密码错误计数与账号锁定
 * <p>
 * 登录与改密校验旧密码共用同一计数源，避免改密接口成为绕过登录锁定的密码猜测通道。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoginFailureLimiter {

    private final CacheClient cacheClient;
    private final SecurityProperties securityProperties;

    /**
     * 检查账号是否锁定
     */
    public void checkLocked(String username) {
        String lockKey = CacheKeyConstant.AUTH_LOGIN_FAIL + username;
        Integer failCount = cacheClient.get(lockKey);

        if (failCount != null && failCount >= securityProperties.getMaxLoginFailCount()) {
            long ttl = cacheClient.getExpire(lockKey);
            long minutes = ttl > 0 ? ttl / 60 + 1 : securityProperties.getLockTime();
            throw new BizException(ResultCode.ACCOUNT_LOCKED, String.format("账号已锁定，请 %d 分钟后重试", minutes));
        }
    }

    /**
     * 记录登录失败
     */
    public void recordFailure(String username) {
        String lockKey = CacheKeyConstant.AUTH_LOGIN_FAIL + username;
        long count = cacheClient.increment(lockKey);

        if (count == 1) {
            cacheClient.expire(lockKey, Duration.ofMinutes(securityProperties.getLockTime()));
        }

        int remaining = securityProperties.getMaxLoginFailCount() - (int) count;
        if (remaining > 0) {
            log.warn("登录失败 | Username: {} | 剩余尝试次数: {}", username, remaining);
        } else {
            log.warn("账号锁定 | Username: {} | 锁定时间: {}分钟", username, securityProperties.getLockTime());
        }
    }

    /**
     * 清除登录失败记录
     */
    public void clear(String username) {
        cacheClient.delete(CacheKeyConstant.AUTH_LOGIN_FAIL + username);
    }
}
