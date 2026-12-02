package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * 秒传预检：文件内容 SHA-256 + 大小
 */
public record FileHashQuery(
        /** 内容 SHA-256，64 位小写十六进制 */
        @NotNull
        @Pattern(regexp = "[0-9a-f]{64}")
        String sha256,

        /** 文件大小（字节） */
        @NotNull
        @Positive
        Long size
) {
}
