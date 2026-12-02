package com.alpha.server;

import lombok.extern.slf4j.Slf4j;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.net.InetAddress;
import java.time.ZoneId;
import java.util.TimeZone;

@Slf4j
@MapperScan("com.alpha.**.mapper")
@EnableCaching
@SpringBootApplication(scanBasePackages = "com.alpha")
public class QuantumApplication {

    static final String TIME_ZONE_KEY = "APP_TIME_ZONE";

    static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";

    public static void main(String[] args) {
        // 会话时区只能经 JVM 默认时区固定：PG 驱动建连时按 JVM 默认时区发送 TimeZone 启动参数，
        // 服务端在 options 之后应用它，连接参数里的 -c TimeZone 会被覆盖。须在任何连接建立前设置。
        TimeZone.setDefault(TimeZone.getTimeZone(appTimeZone(System.getProperty(TIME_ZONE_KEY), System.getenv(TIME_ZONE_KEY))));
        ConfigurableApplicationContext context = SpringApplication.run(QuantumApplication.class, args);
        printStartupInfo(context);
    }

    /** 系统属性优先于环境变量，均未配置时取东八区。 */
    static ZoneId appTimeZone(String systemProperty, String env) {
        if (systemProperty != null) {
            return ZoneId.of(systemProperty);
        }
        return ZoneId.of(env != null ? env : DEFAULT_TIME_ZONE);
    }

    /**
     * 打印启动信息
     */
    private static void printStartupInfo(ConfigurableApplicationContext context) {
        try {
            Environment env = context.getEnvironment();
            String ip = InetAddress.getLocalHost().getHostAddress();
            String port = env.getProperty("server.port", "8080");
            String contextPath = env.getProperty("server.servlet.context-path", "");
            String appName = env.getProperty("spring.application.name", "Quantum");

            log.info("""
                            
                            ----------------------------------------------------------
                            \tApplication '{}' is running! Access URLs:
                            \tLocal:    http://localhost:{}{}
                            \tExternal: http://{}:{}{}
                            \tDoc:      http://{}:{}{}/swagger-ui/index.html
                            ----------------------------------------------------------
                            """,
                    appName, port, contextPath, ip, port, contextPath, ip, port, contextPath);
        } catch (Exception e) {
            log.warn("获取启动信息失败", e);
        }
    }
}