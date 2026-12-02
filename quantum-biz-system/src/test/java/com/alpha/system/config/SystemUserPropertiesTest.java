package com.alpha.system.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/** system.user.* 行数上限在启动时校验范围 [1, 1_000_000]，越界即启动失败。 */
class SystemUserPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class);

    @Test
    void inRangeLimitsBind() {
        runner.withPropertyValues("system.user.export-max-rows=1", "system.user.import-max-rows=1000000")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(SystemUserProperties.class).getExportMaxRows()).isEqualTo(1);
                    assertThat(context.getBean(SystemUserProperties.class).getImportMaxRows()).isEqualTo(1_000_000);
                });
    }

    @Test
    void outOfRangeLimitsFailAtStartup() {
        for (String value : new String[] {
                "system.user.export-max-rows=0", "system.user.export-max-rows=1000001",
                "system.user.import-max-rows=0", "system.user.import-max-rows=-5", "system.user.import-max-rows=1000001"}) {
            runner.withPropertyValues(value).run(context -> assertThat(context).as(value).hasFailed());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(SystemUserProperties.class)
    static class Config {
    }
}
