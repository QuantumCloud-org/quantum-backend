package com.alpha.orm.config;

import com.mybatisflex.spring.FlexTransactionManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 自建 MyBatis-Flex 事务管理器，使 spring.transaction.*（如 default-timeout）生效。
 * <p>
 * starter 的 FlexTransactionAutoConfiguration 直接 new FlexTransactionManager，且因 ConditionalOnMissingBean
 * 让 Boot 的 DataSourceTransactionManagerAutoConfiguration 退出，而 Boot 只在后者里应用 TransactionManagerCustomizers。
 * 这里按 Boot 同样方式定义 transactionManager bean，starter 的自动配置随之让出。
 */
@Configuration(proxyBeanMethods = false)
public class FlexTransactionConfig {

    @Bean
    public FlexTransactionManager transactionManager(ObjectProvider<TransactionManagerCustomizers> customizers) {
        FlexTransactionManager transactionManager = new FlexTransactionManager();
        customizers.ifAvailable(customizer -> customizer.customize(transactionManager));
        return transactionManager;
    }
}
