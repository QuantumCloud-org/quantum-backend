package com.alpha.orm.config;

import com.mybatisflex.core.FlexGlobalConfig;
import com.mybatisflex.core.keygen.KeyGeneratorFactory;
import com.mybatisflex.core.keygen.KeyGenerators;
import com.mybatisflex.core.keygen.impl.SnowFlakeIDKeyGenerator;
import com.mybatisflex.spring.boot.MyBatisFlexCustomizer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 用配置的 workerId / datacenterId 覆盖 MyBatis-Flex 默认雪花生成器（默认按本机 MAC 推导，多实例可能撞号）。
 * <p>
 * 生成器在构造时创建，越界参数让本 bean 创建失败即启动失败。注册放在 MyBatisFlexCustomizer：
 * 它在 MybatisFlexAutoConfiguration#afterPropertiesSet 中回调，早于 sqlSessionFactory 构建 MappedStatement，
 * 而 CustomKeyGenerator 在构造时就从 KeyGeneratorFactory 取走生成器实例，之后再注册不会生效。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SnowflakeIdProperties.class)
public class SnowflakeIdConfig implements MyBatisFlexCustomizer {

    private final SnowFlakeIDKeyGenerator generator;

    public SnowflakeIdConfig(SnowflakeIdProperties properties) {
        this.generator = new SnowFlakeIDKeyGenerator(properties.getWorkerId(), properties.getDatacenterId());
    }

    @Override
    public void customize(FlexGlobalConfig globalConfig) {
        KeyGeneratorFactory.register(KeyGenerators.snowFlakeId, generator);
    }
}
