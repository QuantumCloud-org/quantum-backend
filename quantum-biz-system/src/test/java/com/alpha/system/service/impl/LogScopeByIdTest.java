package com.alpha.system.service.impl;

import com.alpha.system.config.SystemLogProperties;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.logging.entity.SysOperLog;
import com.alpha.orm.aspect.DataScopeAspect;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.system.mapper.SysLoginLogMapper;
import com.alpha.system.mapper.SysOperLogMapper;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.core.table.TableDef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.core.task.TaskExecutor;

import java.util.LinkedHashSet;
import java.util.List;

import static com.alpha.logging.entity.table.SysOperLogTableDef.SYS_OPER_LOG;
import static com.alpha.system.domain.table.SysLoginLogTableDef.SYS_LOGIN_LOG;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 日志按 id 读 / 删与列表同一数据范围：范围外即不存在，批量删除只删可见行。
 */
class LogScopeByIdTest {

    private final SysOperLogMapper operLogMapper = mock(SysOperLogMapper.class);
    private final SysLoginLogMapper loginLogMapper = mock(SysLoginLogMapper.class);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void operLogOutsideTheDataScopeIsNotFound() {
        UserContext.setUser(deptManager());
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        when(operLogMapper.selectOneByQuery(query.capture())).thenReturn(null);

        assertThatThrownBy(() -> scoped(new SysOperLogServiceImpl(operLogMapper, new SystemLogProperties())).selectOperLogById(7L))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));

        assertThat(sql(query.getValue(), SYS_OPER_LOG)).contains("\"oper_id\" = 7").contains("\"dept_id\" IN (10, 11)");
        verify(operLogMapper, never()).selectOneById(any());
    }

    @Test
    void operLogInsideTheDataScopeIsReturned() {
        UserContext.setUser(selfUser());
        var row = new SysOperLog();
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        when(operLogMapper.selectOneByQuery(query.capture())).thenReturn(row);

        assertThat(scoped(new SysOperLogServiceImpl(operLogMapper, new SystemLogProperties())).selectOperLogById(7L)).isSameAs(row);

        assertThat(sql(query.getValue(), SYS_OPER_LOG)).contains("\"oper_user_id\" = 9");
    }

    @Test
    void operLogDeleteOnlyRemovesVisibleRows() {
        UserContext.setUser(deptManager());

        scoped(new SysOperLogServiceImpl(operLogMapper, new SystemLogProperties())).deleteOperLogByIds(List.of(7L, 8L));

        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(operLogMapper).deleteByQuery(query.capture());
        verify(operLogMapper, never()).deleteBatchByIds(any());
        assertThat(sql(query.getValue(), SYS_OPER_LOG)).contains("\"oper_id\" IN (7, 8)").contains("\"dept_id\" IN (10, 11)");
    }

    @Test
    void loginLogDeleteOnlyRemovesLoginsOfVisibleUsers() {
        UserContext.setUser(deptManager());

        scoped(new SysLoginLogServiceImpl(loginLogMapper, mock(TaskExecutor.class), new SystemLogProperties())).deleteLoginLogByIds(List.of(7L, 8L));

        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(loginLogMapper).deleteByQuery(query.capture());
        verify(loginLogMapper, never()).deleteBatchByIds(any());
        assertThat(sql(query.getValue(), SYS_LOGIN_LOG)).contains("\"info_id\" IN (7, 8)")
                .contains("\"username\" IN (SELECT \"username\" FROM \"sys_user\" WHERE \"sys_user\".\"dept_id\" IN (10, 11))");
    }

    private static String sql(QueryWrapper query, TableDef table) {
        return query.from(table).toSQL(DbType.POSTGRE_SQL);
    }

    private static <T> T scoped(T target) {
        var factory = new AspectJProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAspect(new DataScopeAspect());
        return factory.getProxy();
    }

    private static LoginUser selfUser() {
        return new LoginUser().setUserId(9L).setUsername("alice").setDeptId(10L)
                .setDataScope(DataScopeType.SELF.getCode());
    }

    private static LoginUser deptManager() {
        return new LoginUser().setUserId(9L).setUsername("alice").setDeptId(10L)
                .setDeptIds(new LinkedHashSet<>(List.of(10L, 11L)))
                .setDataScope(DataScopeType.CUSTOM.getCode());
    }
}
