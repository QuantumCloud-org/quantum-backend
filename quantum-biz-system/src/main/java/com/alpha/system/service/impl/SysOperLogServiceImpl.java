package com.alpha.system.service.impl;

import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import com.alpha.logging.dto.LogPageQuery;
import com.alpha.logging.entity.SysOperLog;
import com.alpha.logging.service.ISysOperLogService;
import com.alpha.orm.interceptor.DataPermissionInterceptor;
import com.alpha.orm.permission.DataScope;
import com.alpha.system.config.SystemLogProperties;
import com.alpha.system.mapper.SysOperLogMapper;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

import static com.alpha.logging.entity.table.SysOperLogTableDef.SYS_OPER_LOG;

/**
 * 操作日志 Service 实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysOperLogServiceImpl extends ServiceImpl<SysOperLogMapper, SysOperLog> implements ISysOperLogService {

    private final SysOperLogMapper operLogMapper;
    private final SystemLogProperties logProperties;

    /**
     * 异步新增操作日志
     */
    @Override
    public void insertOperLog(SysOperLog operLog) {
        operLogMapper.insert(operLog);
    }

    @Override
    @DataScope(deptField = "dept_id", userField = "oper_user_id")
    public Page<SysOperLog> selectOperLogPage(SysOperLog query, LogPageQuery pageQuery) {
        QueryWrapper wrapper = buildQueryWrapper(query, pageQuery);
        DataPermissionInterceptor.applyDataScope(wrapper, "");
        wrapper.orderBy(SYS_OPER_LOG.OPER_ID.desc());
        return operLogMapper.paginate(
                Page.of(pageQuery.getPageNum(), pageQuery.getPageSize()),
                wrapper
        );
    }

    @Override
    @DataScope(deptField = "dept_id", userField = "oper_user_id")
    public SysOperLog selectOperLogById(Long operId) {
        QueryWrapper wrapper = QueryWrapper.create().where(SYS_OPER_LOG.OPER_ID.eq(operId));
        DataPermissionInterceptor.applyDataScope(wrapper, "");
        SysOperLog operLog = operLogMapper.selectOneByQuery(wrapper);
        if (operLog == null) {
            throw new BizException(ResultCode.DATA_NOT_FOUND, "操作日志不存在");
        }
        return operLog;
    }

    @Override
    @DataScope(deptField = "dept_id", userField = "oper_user_id")
    public void deleteOperLogByIds(List<Long> operIds) {
        if (operIds != null && !operIds.isEmpty()) {
            QueryWrapper wrapper = QueryWrapper.create().where(SYS_OPER_LOG.OPER_ID.in(operIds));
            DataPermissionInterceptor.applyDataScope(wrapper, "");
            operLogMapper.deleteByQuery(wrapper);
        }
    }

    @Override
    public void cleanOperLog() {
        operLogMapper.cleanOperLog();
    }

    @Override
    public int deleteOperLogByDays(int days) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(days);
        int total = 0;
        int removed;
        do {
            removed = operLogMapper.deleteOperLogBatchBefore(cutoff, LogTimeRange.DELETE_BATCH_SIZE);
            total += removed;
        } while (removed == LogTimeRange.DELETE_BATCH_SIZE);
        return total;
    }

    /**
     * 构建查询条件
     */
    private QueryWrapper buildQueryWrapper(SysOperLog query, LogPageQuery pageQuery) {
        return QueryWrapper.create()
                .where(SYS_OPER_LOG.TITLE.likeLeft(query.getTitle()).when(StringUtils.hasText(query.getTitle())))
                .and(SYS_OPER_LOG.BUSINESS_TYPE.eq(query.getBusinessType()).when(query.getBusinessType() != null))
                .and(SYS_OPER_LOG.OPER_NAME.likeLeft(query.getOperName()).when(StringUtils.hasText(query.getOperName())))
                .and(SYS_OPER_LOG.STATUS.eq(query.getStatus()).when(query.getStatus() != null))
                .and(SYS_OPER_LOG.OPER_TIME.ge(pageQuery.getBeginTime()).when(pageQuery.getBeginTime() != null))
                .and(SYS_OPER_LOG.OPER_TIME.ge(LocalDateTime.now().minusDays(logProperties.getDefaultQueryDays())).when(pageQuery.getBeginTime() == null))
                .and(SYS_OPER_LOG.OPER_TIME.le(pageQuery.getEndTime()).when(pageQuery.getEndTime() != null));
    }
}
