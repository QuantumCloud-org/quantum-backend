package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.io.Serial;
import java.io.Serializable;

/**
 * 重置密码请求
 */
public record ResetPasswordRequest(
        @NotNull(message = "用户ID不能为空")
        Long userId,

        @NotNull(message = "版本号不能为空")
        Long version,

        @NotBlank(message = "新密码不能为空")
        String password
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
