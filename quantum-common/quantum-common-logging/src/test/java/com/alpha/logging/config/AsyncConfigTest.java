package com.alpha.logging.config;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 审计池线程可能在请求线程（含虚拟线程）里被惰性创建；UserContext 不继承且池线程工厂也关闭继承，
 * 后续任务不会读到上一个请求的身份。
 */
class AsyncConfigTest {

    private final List<ThreadPoolTaskExecutor> executors = new ArrayList<>();

    @AfterEach
    void tearDown() {
        UserContext.clear();
        executors.forEach(ThreadPoolTaskExecutor::shutdown);
    }

    @Test
    void auditPoolThreadsCreatedByARequestDoNotCarryItsUser() throws Exception {
        var config = new AsyncConfig(new AuditExecutorProperties());
        var asyncExecutor = start((ThreadPoolTaskExecutor) config.getAsyncExecutor());
        var loginAuditExecutor = start(config.loginAuditExecutor());

        for (var executor : List.of(asyncExecutor, loginAuditExecutor)) {
            assertThat(onVirtualRequestThread("alice", () -> userSeenBy(executor))).isNull();
            assertThat(onVirtualRequestThread("bob", () -> userSeenBy(executor))).isNull();
        }
    }

    @Test
    void poolSizesComeFromAuditExecutorProperties() {
        var properties = new AuditExecutorProperties();
        properties.getPool().setCoreSize(3);
        properties.getPool().setMaxSize(6);
        properties.getPool().setQueueCapacity(32);
        properties.getLoginPool().setCoreSize(2);
        properties.getLoginPool().setMaxSize(5);
        properties.getLoginPool().setQueueCapacity(16);
        var config = new AsyncConfig(properties);

        var audit = start((ThreadPoolTaskExecutor) config.getAsyncExecutor());
        var login = start(config.loginAuditExecutor());

        assertThat(audit.getCorePoolSize()).isEqualTo(3);
        assertThat(audit.getMaxPoolSize()).isEqualTo(6);
        assertThat(audit.getQueueCapacity()).isEqualTo(32);
        assertThat(login.getCorePoolSize()).isEqualTo(2);
        assertThat(login.getMaxPoolSize()).isEqualTo(5);
        assertThat(login.getQueueCapacity()).isEqualTo(16);
    }

    @Test
    void defaultsMatchTheFormerPoolSizes() {
        var defaults = new AuditExecutorProperties();
        assertThat(defaults.getPool()).extracting("coreSize", "maxSize", "queueCapacity").containsExactly(2, 4, 256);
        assertThat(defaults.getLoginPool()).extracting("coreSize", "maxSize", "queueCapacity").containsExactly(1, 2, 128);
        assertThat(defaults.getEnqueueTimeout()).isEqualTo(java.time.Duration.ofSeconds(1));
    }

    private ThreadPoolTaskExecutor start(ThreadPoolTaskExecutor executor) {
        executor.initialize();
        executors.add(executor);
        return executor;
    }

    /** 模拟一次虚拟线程上的请求：设置当前用户后向线程池提交任务 */
    private static <T> T onVirtualRequestThread(String username, Callable<T> work) throws Exception {
        var result = new CompletableFuture<T>();
        Thread.ofVirtual().start(() -> {
            UserContext.setUser(new LoginUser().setUsername(username));
            try {
                result.complete(work.call());
            } catch (Exception e) {
                result.completeExceptionally(e);
            } finally {
                UserContext.clear();
            }
        });
        return result.get(5, TimeUnit.SECONDS);
    }

    private static String userSeenBy(ThreadPoolTaskExecutor executor) throws Exception {
        return executor.submit(UserContext::getUsername).get(5, TimeUnit.SECONDS);
    }
}
