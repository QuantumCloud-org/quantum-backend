package com.alpha.security.crypto;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 应用层端到端加密配置（线协议 v1）
 */
@Data
@Component
@ConfigurationProperties(prefix = "security.crypto")
public class E2eProperties {

    /**
     * 是否强制加密（D21 默认开启，含 dev）；关闭时不校验、不加密，握手仍可用
     */
    private boolean enabled = true;

    /**
     * 握手签名私钥（ECDSA P-256，PKCS#8 DER 的 base64），只经环境变量 SECURITY_CRYPTO_SIGNING_PRIVATE_KEY 注入，禁止入仓库。
     * prod 开启加密时缺失则启动失败；非 prod 缺失时生成临时密钥。
     */
    @ToString.Exclude
    private String signingPrivateKey;

    /**
     * 会话密钥有效期（滑动续期）
     */
    private Duration sessionTtl = Duration.ofMinutes(30);

    /**
     * 每个 IP 每分钟允许的握手次数
     */
    private int handshakeRatePerMinute = 30;

    /**
     * 请求时间戳与服务器时钟的允许偏差（±）；nonce 保留期由它推导
     */
    private Duration clockSkew = Duration.ofSeconds(60);

    /**
     * 加密响应的明文缓冲上限（字节），超限改写为加密的系统错误；大文件走白名单的二进制下载接口
     */
    private int maxResponseBytes = 8 * 1024 * 1024;
}
