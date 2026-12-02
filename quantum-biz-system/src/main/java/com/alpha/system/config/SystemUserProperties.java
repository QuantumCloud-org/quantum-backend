package com.alpha.system.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 用户管理配置属性（导入 / 导出行数上限）
 */
@Data
@Component
@ConfigurationProperties(prefix = "system.user")
public class SystemUserProperties {

    /**
     * 单次导出的最大行数
     */
    private int exportMaxRows = 10000;

    /**
     * 单次导入的最大行数
     */
    private int importMaxRows = 1000;
}
