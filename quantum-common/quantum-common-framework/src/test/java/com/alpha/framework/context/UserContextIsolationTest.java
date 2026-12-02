package com.alpha.framework.context;

import com.alpha.framework.entity.LoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请求上下文不跨线程继承：请求线程里新建的线程（虚拟线程、开启虚拟线程后的 applicationTaskExecutor、
 * 惰性创建的 Netty 等池线程）都不得带上该请求的用户与链路信息。
 */
class UserContextIsolationTest {

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void virtualThreadStartedByARequestSeesNoContext() throws Exception {
        bindRequest();
        var seen = new CompletableFuture<String[]>();

        Thread.ofVirtual().start(() -> seen.complete(snapshot())).join();

        assertThat(seen.get(5, TimeUnit.SECONDS)).containsOnlyNulls();
    }

    @Test
    void virtualApplicationTaskExecutorSeesNoContext() throws Exception {
        bindRequest();
        // spring.threads.virtual.enabled=true 时 Boot 的 applicationTaskExecutor 即此配置
        var executor = new SimpleAsyncTaskExecutor("app-task-");
        executor.setVirtualThreads(true);

        String[] seen = executor.submit(UserContextIsolationTest::snapshot).get(5, TimeUnit.SECONDS);

        assertThat(seen).containsOnlyNulls();
    }

    private static void bindRequest() {
        UserContext.setUser(new LoginUser().setUserId(9L).setUsername("alice"));
        UserContext.setIp("10.0.0.1");
        UserContext.setTraceId("trace-1");
        UserContext.setUserAgent("Mozilla/5.0");
        UserContext.setRequestUri("/system/user");
    }

    private static String[] snapshot() {
        String user = UserContext.getUser() == null ? null : UserContext.getUsername();
        return new String[]{user, UserContext.getIp(), UserContext.getTraceId(), UserContext.getUserAgent(),
                UserContext.getRequestUri()};
    }
}
