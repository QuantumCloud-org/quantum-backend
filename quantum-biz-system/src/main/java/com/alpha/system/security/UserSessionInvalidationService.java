package com.alpha.system.security;

import com.alpha.security.token.TokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.CollectionUtils;

/**
 * 用户会话事件处理器
 * <p>
 * - UserCacheRefreshEvent: 资料/角色/部门/菜单变更 → 刷新 Redis LoginUser 缓存，用户无感
 * - ForceLogoutEvent: 改密码/删除/禁用 → 踢下线，要求重新登录
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserSessionInvalidationService {

    private final TokenService tokenService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCacheRefresh(UserCacheRefreshEvent event) {
        if (CollectionUtils.isEmpty(event.userIds())) return;
        log.info("用户缓存刷新 | userIds: {}", event.userIds());
        // 身份与权限批量加载（常数次查询），仍在提交后同步执行，避免与强制下线的顺序竞争
        tokenService.refreshUserCaches(event.userIds());
    }

    @Order(0)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onForceLogout(ForceLogoutEvent event) {
        if (CollectionUtils.isEmpty(event.userIds())) return;
        log.info("强制下线 | userIds: {}", event.userIds());
        event.userIds().forEach(tokenService::kickOut);
    }
}
