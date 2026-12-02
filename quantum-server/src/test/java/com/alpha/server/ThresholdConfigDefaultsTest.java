package com.alpha.server;

import com.alpha.security.config.SecurityProperties;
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

    private static Binder baseline() throws IOException {
        var sources = new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        return new Binder(ConfigurationPropertySources.from(sources), new PropertySourcesPlaceholdersResolver(sources));
    }
}
