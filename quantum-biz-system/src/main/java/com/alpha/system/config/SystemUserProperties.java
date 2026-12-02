package com.alpha.system.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * 用户管理配置属性（导入 / 导出行数上限），取值范围 [1, 1_000_000]，越界启动失败
 */
@Data
@Component
@Validated
@ConfigurationProperties(prefix = "system.user")
public class SystemUserProperties {

    /**
     * 单次导出的最大行数
     */
    @Min(1)
    @Max(1_000_000)
    private int exportMaxRows = 10000;

    /**
     * 单次导入的最大行数
     */
    @Min(1)
    @Max(1_000_000)
    private int importMaxRows = 1000;
}
