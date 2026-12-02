package com.alpha.logging.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 审计异步线程池（有界平台线程，保留背压）
 */
@Data
@Component
@ConfigurationProperties(prefix = "quantum.audit")
public class AuditExecutorProperties {

    /**
     * 操作日志等通用审计池
     */
    private Pool pool = new Pool(2, 4, 256);

    /**
     * 登录审计池；满载时调用方改为同步落库
     */
    private Pool loginPool = new Pool(1, 2, 128);

    /**
     * 通用审计池队列满时，提交方最多等待入队的时间
     */
    private Duration enqueueTimeout = Duration.ofSeconds(1);

    @Data
    public static class Pool {

        private int coreSize;

        private int maxSize;

        private int queueCapacity;

        public Pool() {
        }

        Pool(int coreSize, int maxSize, int queueCapacity) {
            this.coreSize = coreSize;
            this.maxSize = maxSize;
            this.queueCapacity = queueCapacity;
        }
    }
}
