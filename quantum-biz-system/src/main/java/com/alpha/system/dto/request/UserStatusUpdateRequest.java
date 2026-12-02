package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotNull;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户状态更新请求
 */
public record UserStatusUpdateRequest(
        @NotNull(message = "用户ID不能为空")
        Long userId,

        @NotNull(message = "版本号不能为空")
        Long version,

        @NotNull(message = "状态不能为空")
        Integer status
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
