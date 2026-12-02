package com.alpha.framework.config;

import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * 请求并发上限：虚拟线程下 Tomcat 不再有线程数上限，由 RequestConcurrencyFilter 排队，
 * 避免突发流量压垮固定大小的数据库 / Redis 连接池。
 * <p>
 * 启动时校验：max ≥ 1、acquire-timeout 为正，否则启动失败（0 许可会让所有请求 503）。
 */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "server.request-concurrency")
public class RequestConcurrencyProperties {

    /** 同时处理的请求数上限 */
    @Min(1)
    private int max = 200;

    /** 超出上限的请求最长排队时间，超时返回 503 */
    @DurationMin(nanos = 1)
    private Duration acquireTimeout = Duration.ofSeconds(10);
}
