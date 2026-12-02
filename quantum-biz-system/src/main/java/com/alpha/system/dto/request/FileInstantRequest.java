package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 秒传：命中当前用户可见的同内容文件时登记一条记录
 */
public record FileInstantRequest(
        /** 内容 SHA-256，64 位小写十六进制 */
        @NotNull
        @Pattern(regexp = "[0-9a-f]{64}")
        String sha256,

        /** 文件大小（字节） */
        @NotNull
        @Positive
        Long size,

        @NotBlank
        @Size(max = 255)
        String originalName,

        String bizType,

        Long bizId
) {
}
