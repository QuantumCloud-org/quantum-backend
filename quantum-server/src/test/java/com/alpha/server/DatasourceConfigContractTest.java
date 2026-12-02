package com.alpha.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.transaction.autoconfigure.TransactionProperties;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 数据源配置契约：PG 连接参数与 Hikari 只在基线 application.yml 定义，profile 只给 URL / 凭证。
 * <p>
 * 只加载 yml 做绑定，不启动上下文、不连库；断言只看 URL 查询串与非凭证键，不输出凭证与主机。
 */
class DatasourceConfigContractTest {

    private static final String HIKARI = "spring.datasource.hikari.";

    /** AC1: URL 只保留 PG 认可的参数，MySQL 参数全部删除。 */
    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    void urlCarriesNoMysqlParameters(String profile) throws IOException {
        String url = binder(profile).bind("spring.datasource.url", String.class).get();
        List<String> keys = Arrays.stream(url.substring(url.indexOf('?') + 1).split("&"))
                .map(pair -> pair.substring(0, pair.indexOf('=')))
                .toList();
        assertThat(keys).containsExactlyInAnyOrder("currentSchema", "prepareThreshold", "stringtype");
    }

    /**
     * AC1: 批量改写、应用名与三类超时经 data-source-properties 交给 PG 驱动。
     * <p>
     * 不放 TimeZone：驱动按 JVM 默认时区发送 TimeZone 启动参数并覆盖 options，时区改在 main 入口固定。
     */
    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    void driverPropertiesCarryRewriteAppNameAndTimeouts(String profile) throws IOException {
        Map<String, String> props = binder(profile)
                .bind(HIKARI + "data-source-properties", Bindable.mapOf(String.class, String.class)).get();
        assertThat(props).containsEntry("reWriteBatchedInserts", "true")
                .containsEntry("ApplicationName", "quantum-backend");
        assertThat(props.get("options").split(" (?=-c )")).containsExactly(
                "-c statement_timeout=30000",
                "-c lock_timeout=10000",
                "-c idle_in_transaction_session_timeout=60000");
    }

    /** AC2: 固定池参数只在基线定义，两个 profile 生效值一致；dev 额外开泄漏检测。 */
    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    void hikariPoolIsDefinedOnceInTheBaseline(String profile) throws IOException {
        Binder binder = binder(profile);
        assertThat(binder.bind(HIKARI + "pool-name", String.class).get()).isEqualTo("quantum");
        assertThat(binder.bind(HIKARI + "maximum-pool-size", Integer.class).get()).isEqualTo(20);
        assertThat(binder.bind(HIKARI + "minimum-idle", Integer.class).get()).isEqualTo(20);
        assertThat(binder.bind(HIKARI + "connection-timeout", Long.class).get()).isEqualTo(5000L);
        assertThat(binder.bind(HIKARI + "max-lifetime", Long.class).get()).isEqualTo(1800000L);
        assertThat(binder.bind(HIKARI + "keepalive-time", Long.class).get()).isEqualTo(300000L);
        assertThat(binder.bind(HIKARI + "leak-detection-threshold", Long.class).isBound()).isEqualTo("dev".equals(profile));
    }

    @Test
    void profilesOnlyAddLeakDetectionToHikari() throws IOException {
        assertThat(keys("application-dev.yml")).filteredOn(key -> key.startsWith(HIKARI))
                .containsExactly(HIKARI + "leak-detection-threshold");
        assertThat(keys("application-prod.yml")).noneMatch(key -> key.startsWith(HIKARI));
    }

    @Test
    void noConnectionTestQueryAnywhere() throws IOException {
        for (String file : List.of("application.yml", "application-dev.yml", "application-prod.yml")) {
            assertThat(keys(file)).noneMatch(key -> key.endsWith("connection-test-query"));
        }
    }

    /** AC2: 事务默认超时 30s。 */
    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    void transactionDefaultTimeoutIsThirtySeconds(String profile) throws IOException {
        TransactionProperties transaction = binder(profile).bind("spring.transaction", TransactionProperties.class).get();
        assertThat(transaction.getDefaultTimeout()).isEqualTo(Duration.ofSeconds(30));
    }

    /** profile 在前（优先），基线在后；占位符只在这两份 yml 内解析，不受本机环境变量影响。 */
    private static Binder binder(String profile) throws IOException {
        List<PropertySource<?>> sources = new ArrayList<>(load("application-" + profile + ".yml"));
        sources.addAll(load("application.yml"));
        return new Binder(ConfigurationPropertySources.from(sources), new PropertySourcesPlaceholdersResolver(sources));
    }

    private static List<String> keys(String file) throws IOException {
        return load(file).stream()
                .flatMap(source -> Arrays.stream(((EnumerablePropertySource<?>) source).getPropertyNames()))
                .toList();
    }

    private static List<PropertySource<?>> load(String file) throws IOException {
        return new YamlPropertySourceLoader().load(file, new ClassPathResource(file));
    }
}
