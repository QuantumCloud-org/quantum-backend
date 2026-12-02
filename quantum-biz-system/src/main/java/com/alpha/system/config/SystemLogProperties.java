package com.alpha.system.config;

import jakarta.validation.constraints.Min;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * 操作日志 / 登录日志查询配置
 */
@Data
@Component
@Validated
@ConfigurationProperties(prefix = "system.log")
public class SystemLogProperties {

    /**
     * 列表未给起始时间时只查最近这么多天；要看更早的日志需显式传 beginTime
     */
    @Min(1)
    private int defaultQueryDays = 30;
}
