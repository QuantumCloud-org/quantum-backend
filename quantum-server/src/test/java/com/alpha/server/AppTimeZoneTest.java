package com.alpha.server;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** JVM 默认时区在 main 入口固定：未配置时东八区，APP_TIME_ZONE（系统属性优先于环境变量）可覆盖。 */
class AppTimeZoneTest {

    @Test
    void defaultsToShanghai() {
        assertThat(QuantumApplication.appTimeZone(null, null)).isEqualTo(ZoneId.of("Asia/Shanghai"));
    }

    @Test
    void envOverridesTheDefault() {
        assertThat(QuantumApplication.appTimeZone(null, "UTC")).isEqualTo(ZoneId.of("UTC"));
    }

    @Test
    void systemPropertyWinsOverEnv() {
        assertThat(QuantumApplication.appTimeZone("Europe/Berlin", "UTC")).isEqualTo(ZoneId.of("Europe/Berlin"));
    }
}
