package com.alpha.security.service.impl;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.CacheClient;
import com.alpha.security.config.SecurityProperties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CaptchaServiceImplTest {
    @Test
    void consumesCaptchaUsingOneCacheOperation() {
        var cache = mock(CacheClient.class);
        String key = CacheKeyConstant.AUTH_CAPTCHA + "challenge";
        when(cache.<String>getAndDelete(key)).thenReturn("abcd", (String) null);
        var service = new CaptchaServiceImpl(cache, new SecurityProperties());
        assertThat(service.verify("challenge", "ABCD")).isTrue();
        assertThat(service.verify("challenge", "ABCD")).isFalse();
        verify(cache, org.mockito.Mockito.times(2)).getAndDelete(key);
    }

    @Test
    void generatesPngWithLowercaseCodeFromUnambiguousCharsetAndCachesIt() throws Exception {
        var cache = mock(CacheClient.class);
        var properties = new SecurityProperties();
        var service = new CaptchaServiceImpl(cache, properties);

        var result = service.generate();

        assertThat(result.key()).matches("[0-9a-f]{32}");
        assertThat(result.length()).isEqualTo(properties.getCaptcha().getLength());
        assertThat(result.image()).startsWith("data:image/png;base64,");
        byte[] png = Base64.getDecoder().decode(result.image().substring("data:image/png;base64,".length()));
        var image = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(image.getWidth()).isEqualTo(properties.getCaptcha().getWidth());
        assertThat(image.getHeight()).isEqualTo(properties.getCaptcha().getHeight());

        var code = ArgumentCaptor.forClass(String.class);
        verify(cache).set(eq(CacheKeyConstant.AUTH_CAPTCHA + result.key()), code.capture(),
                eq(Duration.ofSeconds(properties.getCaptcha().getExpire())));
        assertThat(code.getValue()).matches("[0-9abcdefghjkmnpqrstuvwxyz]{" + properties.getCaptcha().getLength() + "}");
    }

    @Test
    void blankKeyOrCodeIsRejectedWithoutTouchingCache() {
        var cache = mock(CacheClient.class);
        var service = new CaptchaServiceImpl(cache, new SecurityProperties());
        assertThat(service.verify(null, "abcd")).isFalse();
        assertThat(service.verify(" ", "abcd")).isFalse();
        assertThat(service.verify("challenge", "")).isFalse();
        verify(cache, org.mockito.Mockito.never()).getAndDelete(anyString());
    }
}
