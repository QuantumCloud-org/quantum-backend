package com.alpha.system.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.io.Serial;
import java.io.Serializable;

/**
 * 个人资料更新请求
 */
public record ProfileUpdateRequest(
        /**
         * 版本号
         */
        @NotNull(message = "版本号不能为空")
        Long version,

        /**
         * 昵称
         */
        @NotBlank(message = "昵称不能为空")
        @Size(max = 10, message = "昵称长度不能超过10个字符")
        String nickname,

        /**
         * 邮箱
         */
        @Pattern(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", message = "邮箱格式不正确")
        String email,

        /**
         * 手机号
         */
        @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
        String phone,

        /**
         * 性别（0-未知 1-男 2-女）
         */
        @NotNull(message = "性别不能为空")
        @Min(value = 0, message = "性别取值不正确")
        @Max(value = 2, message = "性别取值不正确")
        Integer sex,

        /**
         * 备注
         */
        @Size(max = 500, message = "备注长度不能超过500个字符")
        String remark
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public ProfileUpdateRequest {
        nickname = trim(nickname);
        email = trimToNull(email);
        phone = trimToNull(phone);
        remark = trimToNull(remark);
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static String trimToNull(String value) {
        String trimmed = trim(value);
        return trimmed == null || trimmed.isEmpty() ? null : trimmed;
    }
}
