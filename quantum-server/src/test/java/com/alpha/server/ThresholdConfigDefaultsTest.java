package com.alpha.server;

import com.alpha.cache.config.CacheProperties;
import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.file.config.FileProperties;
import com.alpha.logging.config.AuditExecutorProperties;
import com.alpha.mcp.config.McpProperties;
import com.alpha.orm.config.MybatisFlexAuditProperties;
import com.alpha.security.config.SecurityProperties;
import com.alpha.system.config.SystemLogProperties;
import com.alpha.security.crypto.E2eProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

import org.springframework.util.unit.DataSize;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 原硬编码阈值移入配置后：绑定类默认值与基线 application.yml 都等于原值。
 */
class ThresholdConfigDefaultsTest {

    @Test
    void e2eClockSkewDefaultsToSixtySeconds() throws IOException {
        assertThat(new E2eProperties().getClockSkew()).isEqualTo(Duration.ofSeconds(60));
        assertThat(baseline().bind("security.crypto", E2eProperties.class).get().getClockSkew())
                .isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    void jsonBodyLimitDefaultsToTwoMegabytes() throws IOException {
        assertThat(new SecurityProperties().getMaxJsonBody()).isEqualTo(DataSize.ofMegabytes(2));
        assertThat(baseline().bind("security", SecurityProperties.class).get().getMaxJsonBody())
                .isEqualTo(DataSize.ofMegabytes(2));
    }

    @Test
    void passwordLengthDefaultsToEightToTwenty() throws IOException {
        var defaults = new SecurityProperties();
        assertThat(defaults.getPasswordMinLength()).isEqualTo(8);
        assertThat(defaults.getPasswordMaxLength()).isEqualTo(20);
        SecurityProperties bound = baseline().bind("security", SecurityProperties.class).get();
        assertThat(bound.getPasswordMinLength()).isEqualTo(8);
        assertThat(bound.getPasswordMaxLength()).isEqualTo(20);
    }

    @Test
    void auditPoolsBindTheFormerSizes() throws IOException {
        AuditExecutorProperties bound = baseline().bind("quantum.audit", AuditExecutorProperties.class).get();
        var defaults = new AuditExecutorProperties();
        for (var properties : List.of(defaults, bound)) {
            assertThat(properties.getPool()).extracting("coreSize", "maxSize", "queueCapacity").containsExactly(2, 4, 256);
            assertThat(properties.getLoginPool()).extracting("coreSize", "maxSize", "queueCapacity").containsExactly(1, 2, 128);
            assertThat(properties.getEnqueueTimeout()).isEqualTo(Duration.ofSeconds(1));
        }
    }

    @Test
    void rustfsTimeoutsBindTheFormerValues() throws IOException {
        FileProperties.Rustfs bound = baseline().bind("file", FileProperties.class).get().getRustfs();
        for (var rustfs : List.of(new FileProperties().getRustfs(), bound)) {
            assertThat(rustfs.getApiCallTimeout()).isEqualTo(Duration.ofMinutes(2));
            assertThat(rustfs.getApiCallAttemptTimeout()).isEqualTo(Duration.ofSeconds(45));
        }
    }

    @Test
    void slowSqlThresholdBindsTheFormerValue() throws IOException {
        MybatisFlexAuditProperties bound = baseline().bind("mybatis-flex", MybatisFlexAuditProperties.class).get();
        for (var properties : List.of(new MybatisFlexAuditProperties(), bound)) {
            assertThat(properties.getAudit().getSlowSqlThreshold()).isEqualTo(Duration.ofMillis(1000));
        }
    }

    @Test
    void cacheCapacitiesAndTtlsBindTheFormerValues() throws IOException {
        CacheProperties bound = baseline().bind("cache", CacheProperties.class).get();
        for (var properties : List.of(new CacheProperties(), bound)) {
            assertThat(properties.spec("user"))
                    .isEqualTo(new CacheProperties.Spec(1000, Duration.ofMinutes(10), Duration.ofHours(1)));
            assertThat(properties.spec(CacheKeyConstant.SYS_DICT))
                    .isEqualTo(new CacheProperties.Spec(200, Duration.ofMinutes(30), Duration.ofHours(24)));
            assertThat(properties.getLocal()).extracting("maxSize", "rateLimiterMaxSize", "generationMaxSize", "nonceMaxSize")
                    .containsExactly(50_000L, 50_000L, 50_000L, 2_000_000L);
        }
    }

    @Test
    void mcpCurrentUserCacheBindsTheFormerValues() throws IOException {
        McpProperties bound = baseline().bind("ai.mcp", McpProperties.class).get();
        for (var properties : List.of(new McpProperties(), bound)) {
            assertThat(properties.getCurrentUserCacheTtl()).isEqualTo(Duration.ofSeconds(60));
            assertThat(properties.getCurrentUserCacheMaxSize()).isEqualTo(10_000);
        }
    }

    @Test
    void logDefaultQueryRangeBindsThirtyDays() throws IOException {
        assertThat(new SystemLogProperties().getDefaultQueryDays()).isEqualTo(30);
        assertThat(baseline().bind("system.log", SystemLogProperties.class).get().getDefaultQueryDays()).isEqualTo(30);
    }

    private static Binder baseline() throws IOException {
        var sources = new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        return new Binder(ConfigurationPropertySources.from(sources), new PropertySourcesPlaceholdersResolver(sources));
    }
}
