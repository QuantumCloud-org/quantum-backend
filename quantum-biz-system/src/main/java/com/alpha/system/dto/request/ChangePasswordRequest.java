package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotBlank;

import java.io.Serial;
import java.io.Serializable;

/**
 * 修改本人密码请求
 */
public record ChangePasswordRequest(
        @NotBlank(message = "旧密码不能为空")
        String oldPassword,

        @NotBlank(message = "新密码不能为空")
        String newPassword
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
