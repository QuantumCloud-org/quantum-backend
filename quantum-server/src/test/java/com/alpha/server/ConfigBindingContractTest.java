package com.alpha.server;

import com.alpha.orm.config.MybatisFlexAuditProperties;
import com.alpha.security.config.SecurityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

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
}
