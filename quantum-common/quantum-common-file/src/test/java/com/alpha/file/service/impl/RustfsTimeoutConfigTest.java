package com.alpha.file.service.impl;

import com.alpha.file.config.FileProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3Client;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RustFS 客户端超时取自 file.rustfs.*，默认与原硬编码一致（2min / 45s）。
 */
class RustfsTimeoutConfigTest {

    @Test
    void defaultsMatchTheFormerTimeouts() {
        var rustfs = new FileProperties().getRustfs();
        assertThat(rustfs.getApiCallTimeout()).isEqualTo(Duration.ofMinutes(2));
        assertThat(rustfs.getApiCallAttemptTimeout()).isEqualTo(Duration.ofSeconds(45));
    }

    @Test
    void clientUsesTheConfiguredTimeouts() {
        var properties = new FileProperties();
        properties.getRustfs().setAccessKey("ak");
        properties.getRustfs().setSecretKey("sk");
        properties.getRustfs().setApiCallTimeout(Duration.ofSeconds(30));
        properties.getRustfs().setApiCallAttemptTimeout(Duration.ofSeconds(10));

        S3Client client = ReflectionTestUtils.invokeMethod(new RustfsFileStorageServiceImpl(properties), "getS3Client");

        try (client) {
            var overrides = client.serviceClientConfiguration().overrideConfiguration();
            assertThat(overrides.apiCallTimeout()).contains(Duration.ofSeconds(30));
            assertThat(overrides.apiCallAttemptTimeout()).contains(Duration.ofSeconds(10));
        }
    }
}
