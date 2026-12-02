package com.alpha.framework.util;

import java.util.UUID;

/**
 * 标识生成
 */
public final class IdUtil {

    private IdUtil() {
    }

    /**
     * 32 位小写十六进制随机 UUID（无连字符），基于 SecureRandom
     */
    public static String simpleUuid() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
