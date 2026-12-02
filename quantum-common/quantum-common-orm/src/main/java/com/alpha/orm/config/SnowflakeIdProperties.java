package com.alpha.orm.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 雪花 ID 机器标识。取值 0–31（SnowFlakeIDKeyGenerator 各 5 位），越界时生成器构造抛错、启动失败。
 * <p>
 * 多实例部署时每个实例的 worker-id（或 datacenter-id）必须不同，否则同毫秒内会生成重复 ID。
 */
@Data
@ConfigurationProperties(prefix = "quantum.id.snowflake")
public class SnowflakeIdProperties {

    private long workerId = 0;

    private long datacenterId = 0;
}
