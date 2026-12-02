package com.alpha.system.service.impl;

import com.alpha.orm.permission.DataScope;
import com.alpha.system.config.SystemLogProperties;
import com.alpha.system.domain.SysLoginLog;
import com.alpha.system.mapper.SysLoginLogMapper;
import com.alpha.system.dto.request.LoginLogQuery;
import com.alpha.system.service.ISysLoginLogService;
import com.alpha.system.support.VisibleUsers;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

import static com.alpha.system.domain.table.SysLoginLogTableDef.SYS_LOGIN_LOG;
import static com.alpha.system.domain.table.SysUserTableDef.SYS_USER;

/**
 * 登录日志服务实现
 */
@Slf4j
@Service
public class SysLoginLogServiceImpl extends ServiceImpl<SysLoginLogMapper, SysLoginLog> implements ISysLoginLogService {

    private final SysLoginLogMapper loginLogMapper;
    private final TaskExecutor loginAuditExecutor;
    private final SystemLogProperties logProperties;

    public SysLoginLogServiceImpl(SysLoginLogMapper loginLogMapper,
                                  @Qualifier("loginAuditExecutor") TaskExecutor loginAuditExecutor,
                                  SystemLogProperties logProperties) {
        this.loginLogMapper = loginLogMapper;
        this.loginAuditExecutor = loginAuditExecutor;
        this.logProperties = logProperties;
    }

    @Override
    public void insertLoginLog(SysLoginLog loginLog) {
        try {
            loginAuditExecutor.execute(() -> persistLoginLog(loginLog));
        } catch (TaskRejectedException e) {
            log.warn("登录审计队列不可用，改为同步落库");
            persistLoginLog(loginLog);
        }
    }

    private void persistLoginLog(SysLoginLog loginLog) {
        try {
            loginLogMapper.insert(loginLog);
        } catch (Exception e) {
            log.error("记录登录日志异常: {}", e.getMessage(), e);
        }
    }

    @Override
    @DataScope(userField = "id")
    public Page<SysLoginLog> selectLoginLogPage(LoginLogQuery query) {
        QueryWrapper wrapper = buildQueryWrapper(query);
        // 登录日志只记录了用户名，按用户名关联可见用户
        VisibleUsers.restrict(wrapper, SYS_LOGIN_LOG.USERNAME, SYS_USER.USERNAME);
        wrapper.orderBy(SYS_LOGIN_LOG.INFO_ID.desc());
        return loginLogMapper.paginate(
                Page.of(query.getPageNum(), query.getPageSize()),
                wrapper
        );
    }

    @Override
    @DataScope(userField = "id")
    public void deleteLoginLogByIds(List<Long> infoIds) {
        if (infoIds != null && !infoIds.isEmpty()) {
            QueryWrapper wrapper = QueryWrapper.create().where(SYS_LOGIN_LOG.INFO_ID.in(infoIds));
            VisibleUsers.restrict(wrapper, SYS_LOGIN_LOG.USERNAME, SYS_USER.USERNAME);
            loginLogMapper.deleteByQuery(wrapper);
        }
    }

    @Override
    public void cleanLoginLog() {
        loginLogMapper.cleanLoginLog();
    }

    @Override
    public int cleanExpiredLogs(int days) {
        // 每批独立提交，不再把整段清理包进一个长事务
        LocalDateTime expireTime = LocalDateTime.now().minusDays(days);
        int count = 0;
        int removed;
        do {
            removed = loginLogMapper.deleteBatchBefore(expireTime, LogTimeRange.DELETE_BATCH_SIZE);
            count += removed;
        } while (removed == LogTimeRange.DELETE_BATCH_SIZE);
        log.info("清理过期登录日志 | 保留天数: {} | 删除数量: {}", days, count);
        return count;
    }

    /**
     * 构建查询条件
     */
    private QueryWrapper buildQueryWrapper(LoginLogQuery query) {
        return QueryWrapper.create()
                .where(SYS_LOGIN_LOG.USERNAME.likeLeft(query.getUsername()).when(StringUtils.hasText(query.getUsername())))
                .and(SYS_LOGIN_LOG.IPADDR.like(query.getIpaddr()).when(StringUtils.hasText(query.getIpaddr())))
                .and(SYS_LOGIN_LOG.STATUS.eq(query.getStatus()).when(query.getStatus() != null))
                .and(SYS_LOGIN_LOG.LOGIN_TIME.ge(query.getBeginTime()).when(query.getBeginTime() != null))
                .and(SYS_LOGIN_LOG.LOGIN_TIME.ge(LocalDateTime.now().minusDays(logProperties.getDefaultQueryDays())).when(query.getBeginTime() == null))
                .and(SYS_LOGIN_LOG.LOGIN_TIME.le(query.getEndTime()).when(query.getEndTime() != null));
    }
}
