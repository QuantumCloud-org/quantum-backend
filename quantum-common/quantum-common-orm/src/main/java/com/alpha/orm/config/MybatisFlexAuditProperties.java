package com.alpha.orm.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * MyBatis-Flex 审计 / SQL 打印配置（与 starter 的 MybatisFlexProperties 共用 mybatis-flex 前缀，字段不重叠）
 */
@Data
@Component
@ConfigurationProperties(prefix = "mybatis-flex")
public class MybatisFlexAuditProperties {

    private Audit audit = new Audit();

    private SqlPrint sqlPrint = new SqlPrint();

    @Data
    public static class Audit {

        /**
         * 是否启用 SQL 审计收集
         */
        private boolean enabled = true;

        /**
         * 是否把所有 SQL 写入 sql-audit.log（否则只记慢 SQL）
         */
        private boolean logAllSql = false;

        /**
         * 慢 SQL 告警阈值
         */
        private Duration slowSqlThreshold = Duration.ofMillis(1000);
    }

    @Data
    public static class SqlPrint {

        /**
         * 是否以 debug 级别打印 SQL
         */
        private boolean enabled = true;
    }
}
