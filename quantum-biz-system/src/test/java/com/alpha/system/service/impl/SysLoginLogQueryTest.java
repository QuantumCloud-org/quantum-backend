package com.alpha.system.service.impl;

import com.alpha.system.config.SystemLogProperties;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.system.dto.request.LoginLogQuery;
import com.alpha.system.mapper.SysLoginLogMapper;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.SyncTaskExecutor;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static com.alpha.system.domain.table.SysLoginLogTableDef.SYS_LOGIN_LOG;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 登录日志列表：用户名前缀匹配，未给起始时间默认最近 30 天；保留期清理按批删除。
 */
class SysLoginLogQueryTest {

    private final SysLoginLogMapper mapper = mock(SysLoginLogMapper.class);
    private final SysLoginLogServiceImpl service = new SysLoginLogServiceImpl(mapper, new SyncTaskExecutor(), new SystemLogProperties());

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void usernameUsesPrefixMatchAndDefaultsToTheLast30Days() {
        var query = new LoginLogQuery();
        query.setUsername("ali");

        String sql = listSql(query);

        assertThat(sql).contains("LIKE 'ali%'").doesNotContain("'%ali");
        assertThat(sql).contains("\"login_time\" >= '" + LocalDate.now().minusDays(30));
    }

    @Test
    void explicitBeginTimeWinsOverTheDefault() {
        var query = new LoginLogQuery();
        query.setBeginTime("2020-01-01 00:00:00");

        assertThat(listSql(query)).contains("\"login_time\" >= '2020-01-01 00:00:00'")
                .doesNotContain(LocalDate.now().minusDays(30).toString());
    }

    @Test
    void defaultQueryRangeComesFromConfiguration() {
        var properties = new SystemLogProperties();
        properties.setDefaultQueryDays(7);
        var configured = new SysLoginLogServiceImpl(mapper, new SyncTaskExecutor(), properties);
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));
        var wrapper = ArgumentCaptor.forClass(QueryWrapper.class);
        when(mapper.paginate(any(Page.class), wrapper.capture())).thenReturn(new Page<>());

        configured.selectLoginLogPage(new LoginLogQuery());

        assertThat(wrapper.getValue().from(SYS_LOGIN_LOG).toSQL(DbType.POSTGRE_SQL))
                .contains("\"login_time\" >= '" + LocalDate.now().minusDays(7));
        assertThat(new SystemLogProperties().getDefaultQueryDays()).isEqualTo(30);
    }

    @Test
    void retentionDeletesInBatchesUntilAShortBatch() {
        when(mapper.deleteBatchBefore(any(LocalDateTime.class), eq(5000))).thenReturn(5000, 0);

        assertThat(service.cleanExpiredLogs(30)).isEqualTo(5000);

        verify(mapper, times(2)).deleteBatchBefore(any(LocalDateTime.class), eq(5000));
    }

    private String listSql(LoginLogQuery query) {
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));
        var wrapper = ArgumentCaptor.forClass(QueryWrapper.class);
        when(mapper.paginate(any(Page.class), wrapper.capture())).thenReturn(new Page<>());
        service.selectLoginLogPage(query);
        return wrapper.getValue().from(SYS_LOGIN_LOG).toSQL(DbType.POSTGRE_SQL);
    }
}
