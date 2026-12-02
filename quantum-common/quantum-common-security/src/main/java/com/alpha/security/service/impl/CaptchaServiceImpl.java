package com.alpha.security.service.impl;

import cn.hutool.captcha.CaptchaUtil;
import cn.hutool.captcha.LineCaptcha;
import cn.hutool.captcha.generator.RandomGenerator;
import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.CacheClient;
import com.alpha.framework.util.IdUtil;
import com.alpha.security.config.SecurityProperties;
import com.alpha.security.service.ICaptchaService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * 验证码服务实现
 * <p>
 * 基于 Hutool Captcha + CacheClient 实现（支持 Redis 和 Caffeine 本地缓存）
 */
@Service
@RequiredArgsConstructor
public class CaptchaServiceImpl implements ICaptchaService {

    private final CacheClient cacheClient;
    private final SecurityProperties securityProperties;

    @Override
    public CaptchaResult generate() {
        SecurityProperties.Captcha config = securityProperties.getCaptcha();
        // 生成验证码（排除 i/l/o 等易混淆字符）
        RandomGenerator generator = new RandomGenerator("0123456789abcdefghjkmnpqrstuvwxyz", config.getLength());
        LineCaptcha captcha = CaptchaUtil.createLineCaptcha(config.getWidth(), config.getHeight(), config.getLength(), config.getLineCount());
        captcha.setGenerator(generator);
        // 构造器已用默认字符集生成过一次 code，setGenerator 不会触发重新生成，必须显式调用
        captcha.createCode();

        // 获取验证码文本
        String code = captcha.getCode();

        // 生成唯一 Key
        String key = IdUtil.simpleUuid();

        // 存入 Redis
        String cacheKey = CacheKeyConstant.AUTH_CAPTCHA + key;
        cacheClient.set(cacheKey, code.toLowerCase(), Duration.ofSeconds(config.getExpire()));

        // 返回 Base64 图片
        String imageBase64 = captcha.getImageBase64Data();

        return new CaptchaResult(key, imageBase64, config.getLength());
    }

    @Override
    public boolean verify(String key, String code) {
        if (!StringUtils.hasText(key) || !StringUtils.hasText(code)) {
            return false;
        }

        String cacheKey = CacheKeyConstant.AUTH_CAPTCHA + key;
        String cachedCode = cacheClient.getAndDelete(cacheKey);
        return cachedCode != null && cachedCode.equalsIgnoreCase(code);
    }
}
