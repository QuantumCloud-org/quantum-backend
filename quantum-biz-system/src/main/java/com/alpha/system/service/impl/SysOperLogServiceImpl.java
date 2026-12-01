package com.alpha.system.service.impl;

import com.alpha.logging.dto.LogPageQuery;
import com.alpha.logging.entity.SysOperLog;
import com.alpha.logging.service.ISysOperLogService;
import com.alpha.orm.permission.DataScope;
import com.alpha.system.mapper.SysOperLogMapper;
import com.alpha.system.support.VisibleUsers;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

import static com.alpha.logging.entity.table.SysOperLogTableDef.SYS_OPER_LOG;
import static com.alpha.system.domain.table.SysUserTableDef.SYS_USER;

/**
 * 操作日志 Service 实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysOperLogServiceImpl extends ServiceImpl<SysOperLogMapper, SysOperLog> implements ISysOperLogService {

    private final SysOperLogMapper operLogMapper;

    /**
     * 异步新增操作日志
     */
    @Override
    public void insertOperLog(SysOperLog operLog) {
        operLogMapper.insert(operLog);
    }

    @Override
    @DataScope(userField = "id")
    public Page<SysOperLog> selectOperLogPage(SysOperLog query, LogPageQuery pageQuery) {
        QueryWrapper wrapper = buildQueryWrapper(query, pageQuery);
        // 操作日志只记录了用户名，按用户名关联可见用户
        VisibleUsers.restrict(wrapper, SYS_OPER_LOG.OPER_NAME, SYS_USER.USERNAME);
        wrapper.orderBy(SYS_OPER_LOG.OPER_ID.desc());
        return operLogMapper.paginate(
                Page.of(pageQuery.getPageNum(), pageQuery.getPageSize()),
                wrapper
        );
    }

    @Override
    public SysOperLog selectOperLogById(Long operId) {
        return operLogMapper.selectOneById(operId);
    }

    @Override
    public void deleteOperLogByIds(List<Long> operIds) {
        if (operIds != null && !operIds.isEmpty()) {
            operLogMapper.deleteBatchByIds(operIds);
        }
    }

    @Override
    public void cleanOperLog() {
        operLogMapper.cleanOperLog();
    }

    @Override
    public int deleteOperLogByDays(int days) {
        return operLogMapper.deleteOperLogByDays(days);
    }

    /**
     * 构建查询条件
     */
    private QueryWrapper buildQueryWrapper(SysOperLog query, LogPageQuery pageQuery) {
        return QueryWrapper.create()
                .where(SYS_OPER_LOG.TITLE.like(query.getTitle()).when(StringUtils.hasText(query.getTitle())))
                .and(SYS_OPER_LOG.BUSINESS_TYPE.eq(query.getBusinessType()).when(query.getBusinessType() != null))
                .and(SYS_OPER_LOG.OPER_NAME.like(query.getOperName()).when(StringUtils.hasText(query.getOperName())))
                .and(SYS_OPER_LOG.STATUS.eq(query.getStatus()).when(query.getStatus() != null))
                .and(SYS_OPER_LOG.OPER_TIME.ge(pageQuery.getBeginTime()).when(pageQuery.getBeginTime() != null))
                .and(SYS_OPER_LOG.OPER_TIME.le(pageQuery.getEndTime()).when(pageQuery.getEndTime() != null));
    }
}
