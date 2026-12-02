package com.alpha.orm.config;

import com.mybatisflex.spring.FlexTransactionManager;
import com.mybatisflex.spring.boot.v4.FlexTransactionAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizationAutoConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

/** spring.transaction.* 经 Boot 的 TransactionManagerCustomizers 作用到 MyBatis-Flex 的事务管理器（不连库）。 */
class FlexTransactionConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    TransactionManagerCustomizationAutoConfiguration.class, FlexTransactionAutoConfiguration.class))
            .withUserConfiguration(FlexTransactionConfig.class);

    @Test
    void defaultTimeoutAppliesToTheFlexTransactionManager() {
        runner.withPropertyValues("spring.transaction.default-timeout=30").run(context -> {
            assertThat(context).hasSingleBean(FlexTransactionManager.class);
            assertThat(context.getBean(FlexTransactionManager.class).getDefaultTimeout()).isEqualTo(30);
        });
    }
}
