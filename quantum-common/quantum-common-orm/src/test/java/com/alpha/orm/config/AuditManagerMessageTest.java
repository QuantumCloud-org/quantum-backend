package com.alpha.orm.config;

import com.mybatisflex.core.audit.AuditMessage;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class AuditManagerMessageTest {

    @Test
    void slowQueryAuditReadsTheSqlTemplateWithoutInterpolatingParameters() {
        var message = spy(new AuditMessage());
        message.setQuery("SELECT id FROM sys_user WHERE username = ?");
        message.setQueryParams(List.of("synthetic-account"));
        message.setElapsedTime(1_500);

        new AuditManagerMessage(new MybatisFlexAuditProperties()).collect(message);

        verify(message).getQuery();
        verify(message, never()).getFullSql();
    }

    @Test
    void slowSqlThresholdComesFromConfiguration() {
        var properties = new MybatisFlexAuditProperties();
        assertThat(properties.getAudit().getSlowSqlThreshold()).isEqualTo(Duration.ofMillis(1000));
        properties.getAudit().setSlowSqlThreshold(Duration.ofSeconds(2));
        var message = spy(new AuditMessage());
        message.setQuery("SELECT 1");
        message.setElapsedTime(1_500);

        new AuditManagerMessage(properties).collect(message);

        verify(message, never()).getQuery();
    }
}
