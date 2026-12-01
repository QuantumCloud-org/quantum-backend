package com.alpha.system.dto.request;

/**
 * 密码强度约束（请求校验的单一来源，与 security.password-min-length / password-max-length 默认值一致）
 */
public final class PasswordConstraints {

    public static final int MIN_LENGTH = 8;

    public static final int MAX_LENGTH = 20;

    public static final String LENGTH_MESSAGE = "密码长度必须在8-20之间";

    private PasswordConstraints() {
    }
}
