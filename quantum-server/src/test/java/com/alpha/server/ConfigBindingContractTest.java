package com.alpha.server;

import com.alpha.file.config.FileProperties;
import com.alpha.framework.config.RequestConcurrencyProperties;
import com.alpha.orm.config.MybatisFlexAuditProperties;
import com.alpha.security.config.SecurityProperties;
import com.alpha.system.config.SystemUserProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 配置只经 @ConfigurationProperties 读取：security / mybatis-flex 前缀不再有散落的 @Value，
 * 绑定类默认值与原 @Value 默认值一致。
 * <p>
 * 同时守住其余单点收敛：超管判断只在 LoginUser / UserContext，业务代码不引用未声明的 commons-lang3。
 */
class ConfigBindingContractTest {

    @Test
    void noScatteredValueForSecurityOrMybatisFlex() {
        assertThat(SourceScan.linesContaining("@Value(\"${security.")).isEmpty();
        assertThat(SourceScan.linesContaining("@Value(\"${mybatis-flex.")).isEmpty();
    }

    /** 原值：security.captcha.length:4 / width:120 / height:40 / expire:300 / line-count:50 */
    @Test
    void captchaDefaultsMatchTheFormerValueDefaults() {
        SecurityProperties.Captcha captcha = new SecurityProperties().getCaptcha();
        assertThat(captcha.getLength()).isEqualTo(4);
        assertThat(captcha.getWidth()).isEqualTo(120);
        assertThat(captcha.getHeight()).isEqualTo(40);
        assertThat(captcha.getExpire()).isEqualTo(300);
        assertThat(captcha.getLineCount()).isEqualTo(50);
    }

    @Test
    void captchaBindsFromTheSameKeysAlongsideCaptchaRequired() {
        var binder = new Binder(new MapConfigurationPropertySource(Map.of(
                "security.captcha-required", "false",
                "security.captcha.length", "6",
                "security.captcha.width", "160",
                "security.captcha.height", "60",
                "security.captcha.expire", "120",
                "security.captcha.line-count", "10")));
        SecurityProperties bound = binder.bind("security", SecurityProperties.class).get();
        assertThat(bound.isCaptchaRequired()).isFalse();
        assertThat(bound.getCaptcha().getLength()).isEqualTo(6);
        assertThat(bound.getCaptcha().getWidth()).isEqualTo(160);
        assertThat(bound.getCaptcha().getHeight()).isEqualTo(60);
        assertThat(bound.getCaptcha().getExpire()).isEqualTo(120);
        assertThat(bound.getCaptcha().getLineCount()).isEqualTo(10);
    }

    /** 原值：mybatis-flex.audit.enabled:true / sql-print.enabled:true / audit.log-all-sql:false */
    @Test
    void mybatisFlexDefaultsMatchTheFormerValueDefaults() {
        var properties = new MybatisFlexAuditProperties();
        assertThat(properties.getAudit().isEnabled()).isTrue();
        assertThat(properties.getAudit().isLogAllSql()).isFalse();
        assertThat(properties.getSqlPrint().isEnabled()).isTrue();
    }

    @Test
    void mybatisFlexBindsFromTheSameKeys() {
        var binder = new Binder(new MapConfigurationPropertySource(Map.of(
                "mybatis-flex.audit.enabled", "false",
                "mybatis-flex.audit.log-all-sql", "true",
                "mybatis-flex.sql-print.enabled", "false")));
        MybatisFlexAuditProperties bound = binder.bind("mybatis-flex", MybatisFlexAuditProperties.class).get();
        assertThat(bound.getAudit().isEnabled()).isFalse();
        assertThat(bound.getAudit().isLogAllSql()).isTrue();
        assertThat(bound.getSqlPrint().isEnabled()).isFalse();
    }

    @Test
    void adminCheckLivesOnlyInLoginUserAndUserContext() {
        assertThat(SourceScan.linesContaining("boolean isAdmin("))
                .allSatisfy(hit -> assertThat(hit).containsAnyOf("LoginUser.java", "UserContext.java"));
        assertThat(SourceScan.linesContaining("com.alpha.framework.entity.LoginUser.is")).isEmpty();
    }

    @Test
    void noCommonsLang3() {
        assertThat(SourceScan.linesContaining("org.apache.commons.lang3")).isEmpty();
    }

    /** 传输层基线：refresh cookie 默认 Secure（localhost 属安全上下文，本地 http 联调不受影响）。 */
    @Test
    void refreshCookieIsSecureByDefault() throws IOException {
        assertThat(new SecurityProperties().isRefreshCookieSecure()).isTrue();
        assertThat(baseline().bind("security", SecurityProperties.class).get().isRefreshCookieSecure()).isTrue();
    }

    /** 传输层基线：MCP OAuth issuer / resource 默认 https（未注入 AI_MCP_* 时）。 */
    @Test
    void mcpIssuerDefaultsToHttps() throws IOException {
        Binder baseline = baseline();
        assertThat(baseline.bind("ai.mcp.issuer", String.class).get()).startsWith("https://");
        assertThat(baseline.bind("ai.mcp.resource", String.class).get()).startsWith("https://");
    }

    /**
     * 转发头只经 TrustedForwardedProtoFilter 按受信代理采信，不交给 framework/native 无条件解析。
     * Boot 4.2 起用 server.request.header.forwarded.strategy；旧键已弃用，且与新键同时设置会启动失败。
     */
    @Test
    void forwardHeadersStrategyIsPinnedToNone() throws IOException {
        Binder baseline = baseline();
        assertThat(baseline.bind("server.request.header.forwarded.strategy", String.class).get()).isEqualTo("none");
        assertThat(baseline.bind("server.forward-headers-strategy", String.class).isBound()).isFalse();
    }

    /** 用户导入 / 导出行数上限只经 system.user.* 配置，基线显式声明且与类默认值一致。 */
    @Test
    void userRowLimitsBindFromSystemUserWithTheFormerDefaults() throws IOException {
        var defaults = new SystemUserProperties();
        assertThat(defaults.getExportMaxRows()).isEqualTo(10000);
        assertThat(defaults.getImportMaxRows()).isEqualTo(1000);

        SystemUserProperties bound = baseline().bind("system.user", SystemUserProperties.class).get();
        assertThat(bound.getExportMaxRows()).isEqualTo(10000);
        assertThat(bound.getImportMaxRows()).isEqualTo(1000);
    }

    /** 上传大小单一来源：multipart max-file-size 取 file.upload.max-size（MB），且该键在基线配置中显式可见。 */
    @Test
    void multipartMaxFileSizeFollowsFileUploadMaxSize() throws IOException {
        Binder baseline = baseline();
        int maxSizeMb = baseline.bind("file.upload.max-size", Integer.class).get();
        assertThat(maxSizeMb).isEqualTo(new FileProperties.Upload().getMaxSize());
        assertThat(baseline.bind("spring.servlet.multipart.max-file-size", DataSize.class).get())
                .isEqualTo(DataSize.ofMegabytes(maxSizeMb));
        // 批量上传一个请求含多个文件，整请求上限不得小于单文件上限
        assertThat(baseline.bind("spring.servlet.multipart.max-request-size", DataSize.class).get())
                .isGreaterThanOrEqualTo(baseline.bind("spring.servlet.multipart.max-file-size", DataSize.class).get());

        List<PropertySource<?>> sources = new ArrayList<>();
        sources.add(new MapPropertySource("override", Map.of("file.upload.max-size", "20")));
        sources.addAll(new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml")));
        Binder overridden = new Binder(ConfigurationPropertySources.from(sources), new PropertySourcesPlaceholdersResolver(sources));
        assertThat(overridden.bind("spring.servlet.multipart.max-file-size", DataSize.class).get())
                .isEqualTo(DataSize.ofMegabytes(20));
    }

    /** API 文档配置不属于日志：logging 不含 OpenAPI 配置与 springdoc。 */
    @Test
    void loggingCarriesNoOpenApi() throws IOException {
        assertThat(Files.readString(Path.of("../quantum-common/quantum-common-logging/pom.xml"))).doesNotContain("springdoc");
        assertThat(SourceScan.linesContaining("package com.alpha.logging"))
                .noneSatisfy(hit -> assertThat(hit).containsAnyOf("OpenApiConfig", "ApiGroupConfig", "ApiDocProperties"));
    }

    /** swagger 在 dev 仍可用：OpenAPI 配置类位于 @SpringBootApplication 的扫描包内且仍是组件。 */
    @Test
    void openApiConfigStaysInComponentScan() throws ClassNotFoundException {
        String[] scanBasePackages = QuantumApplication.class.getAnnotation(SpringBootApplication.class).scanBasePackages();
        for (String name : List.of("com.alpha.server.config.OpenApiConfig", "com.alpha.server.config.ApiGroupConfig",
                "com.alpha.server.properties.ApiDocProperties")) {
            Class<?> type = Class.forName(name);
            assertThat(scanBasePackages).anySatisfy(base -> assertThat(type.getPackageName()).startsWith(base));
            assertThat(AnnotatedElementUtils.hasAnnotation(type, Component.class)).as(name).isTrue();
        }
    }

    /** 请求线程走虚拟线程；审计等异步任务仍由有界平台线程池承载（AsyncConfig）。 */
    @Test
    void requestsRunOnVirtualThreads() throws IOException {
        assertThat(baseline().bind("spring.threads.virtual.enabled", Boolean.class).orElse(false)).isTrue();
    }

    /** 虚拟线程下 Tomcat 线程上限失效，并发上限改由 RequestConcurrencyFilter 承担 */
    @Test
    void requestConcurrencyReplacesTheTomcatThreadCap() throws IOException {
        Binder baseline = baseline();
        RequestConcurrencyProperties bound = baseline.bind("server.request-concurrency", RequestConcurrencyProperties.class)
                .orElseGet(RequestConcurrencyProperties::new);
        assertThat(bound.getMax()).isEqualTo(200);
        assertThat(bound.getAcquireTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(baseline.bind("server.tomcat.threads.max", Integer.class).isBound()).isFalse();
    }

    /** 只加载基线 application.yml；占位符只在其自身内解析，取默认值而不受本机环境变量影响。 */
    private static Binder baseline() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        return new Binder(ConfigurationPropertySources.from(sources), new PropertySourcesPlaceholdersResolver(sources));
    }
}
