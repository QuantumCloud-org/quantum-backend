package com.alpha.security.crypto;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.CacheClient;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.Result;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 端到端加密握手入口（匿名、加密白名单）
 */
@RestController
@RequestMapping("/crypto")
public class CryptoController {

    public static final String HEADER_DEVICE_ID = "X-Device-Id";

    private final E2eCryptoService cryptoService;
    private final E2eProperties properties;
    private final CacheClient cacheClient;
    private final Environment environment;

    public CryptoController(E2eCryptoService cryptoService, E2eProperties properties, CacheClient cacheClient, Environment environment) {
        this.cryptoService = cryptoService;
        this.properties = properties;
        this.cacheClient = cacheClient;
        this.environment = environment;
    }

    /**
     * 握手：协商会话密钥并绑定 X-Device-Id
     */
    @PostMapping("/handshake")
    public Result<HandshakeResponse> handshake(@RequestBody(required = false) HandshakeRequest request,
                                               @RequestHeader(value = HEADER_DEVICE_ID, required = false) String deviceId) {
        if (!cacheClient.tryAcquire(CacheKeyConstant.CRYPTO_HANDSHAKE_RATE + UserContext.getIp(), properties.getHandshakeRatePerMinute(), 60)) {
            throw new BizException(ResultCode.RATE_LIMIT_EXCEEDED);
        }
        if (request == null || request.v() == null || request.v() != E2eCryptoService.VERSION) {
            throw E2eCryptoService.invalid();
        }
        return Result.ok(cryptoService.handshake(request.clientPub(), deviceId));
    }

    /**
     * 签名公钥（SPKI DER base64），仅非 prod 提供，供 dev 前端首次信任；prod 前端在构建期固定公钥
     */
    @GetMapping("/server-key")
    public Result<ServerKey> serverKey() {
        if (environment.matchesProfiles("prod")) {
            throw new BizException(ResultCode.DATA_NOT_FOUND);
        }
        return Result.ok(new ServerKey(E2eCryptoService.VERSION, E2eCryptoService.b64(cryptoService.signingPublicKeySpki())));
    }

    /**
     * @param v    协议版本
     * @param spki 签名公钥 SubjectPublicKeyInfo DER 的 base64
     */
    public record ServerKey(int v, String spki) {
    }
}
