package com.alpha.orm.config;

import com.mybatisflex.core.FlexGlobalConfig;
import com.mybatisflex.core.keygen.IKeyGenerator;
import com.mybatisflex.core.keygen.KeyGeneratorFactory;
import com.mybatisflex.core.keygen.KeyGenerators;
import com.mybatisflex.core.keygen.impl.SnowFlakeIDKeyGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class SnowflakeIdConfigTest {

    private final IKeyGenerator original = KeyGeneratorFactory.getKeyGenerator(KeyGenerators.snowFlakeId);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(SnowflakeIdConfig.class);

    @AfterEach
    void restore() {
        KeyGeneratorFactory.register(KeyGenerators.snowFlakeId, original);
    }

    @Test
    void registersGeneratorWithConfiguredIds() {
        runner.withPropertyValues("quantum.id.snowflake.worker-id=7", "quantum.id.snowflake.datacenter-id=3")
                .run(context -> {
                    context.getBean(SnowflakeIdConfig.class).customize(FlexGlobalConfig.getDefaultConfig());

                    IKeyGenerator registered = KeyGeneratorFactory.getKeyGenerator(KeyGenerators.snowFlakeId);
                    assertThat(registered).isInstanceOf(SnowFlakeIDKeyGenerator.class);
                    assertThat(((SnowFlakeIDKeyGenerator) registered).getWorkerId()).isEqualTo(7);
                    assertThat(((SnowFlakeIDKeyGenerator) registered).getDataCenterId()).isEqualTo(3);
                });
    }

    @Test
    void defaultsToZeroZero() {
        runner.run(context -> {
            context.getBean(SnowflakeIdConfig.class).customize(FlexGlobalConfig.getDefaultConfig());

            var registered = (SnowFlakeIDKeyGenerator) KeyGeneratorFactory.getKeyGenerator(KeyGenerators.snowFlakeId);
            assertThat(registered.getWorkerId()).isZero();
            assertThat(registered.getDataCenterId()).isZero();
        });
    }

    @Test
    void outOfRangeWorkerIdFailsStartup() {
        runner.withPropertyValues("quantum.id.snowflake.worker-id=32")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    void outOfRangeDatacenterIdFailsStartup() {
        runner.withPropertyValues("quantum.id.snowflake.datacenter-id=-1")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().isInstanceOf(IllegalArgumentException.class));
    }
}
