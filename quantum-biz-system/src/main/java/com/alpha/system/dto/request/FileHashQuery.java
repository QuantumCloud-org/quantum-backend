package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 秒传预检：文件内容 SHA-256 + 大小
 */
@Data
public class FileHashQuery {
    /** 内容 SHA-256，64 位小写十六进制 */
    @NotNull
    @Pattern(regexp = "[0-9a-f]{64}")
    private String sha256;

    /** 文件大小（字节） */
    @NotNull
    @Positive
    private Long size;
}
