package com.alpha.server;

import com.alpha.security.crypto.E2eProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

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

    private static Binder baseline() throws IOException {
        var sources = new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        return new Binder(ConfigurationPropertySources.from(sources), new PropertySourcesPlaceholdersResolver(sources));
    }
}
