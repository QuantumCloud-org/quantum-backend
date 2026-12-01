package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 秒传：命中当前用户可见的同内容文件时登记一条记录
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class FileInstantRequest extends FileHashQuery {
    @NotBlank
    @Size(max = 255)
    private String originalName;

    private String bizType;

    private Long bizId;
}
