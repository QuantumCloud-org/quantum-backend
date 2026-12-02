package com.alpha.framework.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 请求并发上限：虚拟线程下 Tomcat 不再有线程数上限，由 RequestConcurrencyFilter 排队，
 * 避免突发流量压垮固定大小的数据库 / Redis 连接池。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "server.request-concurrency")
public class RequestConcurrencyProperties {

    /** 同时处理的请求数上限 */
    private int max = 200;

    /** 超出上限的请求最长排队时间，超时返回 503 */
    private Duration acquireTimeout = Duration.ofSeconds(10);
}
