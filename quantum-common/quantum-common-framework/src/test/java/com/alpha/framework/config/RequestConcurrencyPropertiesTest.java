package com.alpha.framework.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** server.request-concurrency.* 在启动时校验：max ≥ 1，acquire-timeout 必须为正，否则启动失败。 */
class RequestConcurrencyPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class);

    @Test
    void validSettingsBind() {
        runner.withPropertyValues("server.request-concurrency.max=1", "server.request-concurrency.acquire-timeout=1ms")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    RequestConcurrencyProperties properties = context.getBean(RequestConcurrencyProperties.class);
                    assertThat(properties.getMax()).isEqualTo(1);
                    assertThat(properties.getAcquireTimeout()).isEqualTo(Duration.ofMillis(1));
                });
    }

    @Test
    void defaultsBind() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            RequestConcurrencyProperties properties = context.getBean(RequestConcurrencyProperties.class);
            assertThat(properties.getMax()).isEqualTo(200);
            assertThat(properties.getAcquireTimeout()).isEqualTo(Duration.ofSeconds(10));
        });
    }

    @Test
    void invalidSettingsFailAtStartup() {
        for (String value : new String[] {
                "server.request-concurrency.max=0", "server.request-concurrency.max=-1",
                "server.request-concurrency.acquire-timeout=0s", "server.request-concurrency.acquire-timeout=-1s"}) {
            runner.withPropertyValues(value).run(context -> assertThat(context).as(value).hasFailed());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RequestConcurrencyProperties.class)
    static class Config {
    }
}
