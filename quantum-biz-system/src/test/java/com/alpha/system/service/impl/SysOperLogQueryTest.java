package com.alpha.system.service.impl;

import com.alpha.system.config.SystemLogProperties;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.logging.dto.LogPageQuery;
import com.alpha.logging.entity.SysOperLog;
import com.alpha.system.mapper.SysOperLogMapper;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static com.alpha.logging.entity.table.SysOperLogTableDef.SYS_OPER_LOG;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 操作日志列表：标题/操作人前缀匹配，未给起始时间默认最近 30 天；保留期清理按批删除。
 */
class SysOperLogQueryTest {

    private final SysOperLogMapper mapper = mock(SysOperLogMapper.class);
    private final SysOperLogServiceImpl service = new SysOperLogServiceImpl(mapper, new SystemLogProperties());

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void titleAndOperatorUsePrefixMatchAndDefaultToTheLast30Days() {
        var query = new SysOperLog();
        query.setTitle("用户");
        query.setOperName("adm");

        String sql = listSql(query, new LogPageQuery());

        assertThat(sql).contains("LIKE '用户%'").contains("LIKE 'adm%'").doesNotContain("'%用户").doesNotContain("'%adm");
        assertThat(sql).contains("\"oper_time\" >= '" + LocalDate.now().minusDays(30));
    }

    @Test
    void explicitBeginTimeWinsOverTheDefault() {
        var page = new LogPageQuery();
        page.setBeginTime("2020-01-01 00:00:00");

        String sql = listSql(new SysOperLog(), page);

        assertThat(sql).contains("\"oper_time\" >= '2020-01-01 00:00:00'").doesNotContain(LocalDate.now().minusDays(30).toString());
    }

    @Test
    void defaultQueryRangeComesFromConfiguration() {
        var properties = new SystemLogProperties();
        properties.setDefaultQueryDays(7);
        var configured = new SysOperLogServiceImpl(mapper, properties);
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));
        var wrapper = ArgumentCaptor.forClass(QueryWrapper.class);
        when(mapper.paginate(any(Page.class), wrapper.capture())).thenReturn(new Page<>());

        configured.selectOperLogPage(new SysOperLog(), new LogPageQuery());

        assertThat(wrapper.getValue().from(SYS_OPER_LOG).toSQL(DbType.POSTGRE_SQL))
                .contains("\"oper_time\" >= '" + LocalDate.now().minusDays(7));
    }

    @Test
    void retentionDeletesInBatchesUntilAShortBatch() {
        when(mapper.deleteOperLogBatchBefore(any(LocalDateTime.class), eq(5000))).thenReturn(5000, 5000, 12);

        assertThat(service.deleteOperLogByDays(90)).isEqualTo(10_012);

        verify(mapper, times(3)).deleteOperLogBatchBefore(any(LocalDateTime.class), eq(5000));
    }

    private String listSql(SysOperLog query, LogPageQuery page) {
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));
        var wrapper = ArgumentCaptor.forClass(QueryWrapper.class);
        when(mapper.paginate(any(Page.class), wrapper.capture())).thenReturn(new Page<>());
        service.selectOperLogPage(query, page);
        return wrapper.getValue().from(SYS_OPER_LOG).toSQL(DbType.POSTGRE_SQL);
    }
}
