package com.alpha.system.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record DictTypeUpdateRequest(
        @NotNull
        Long id,

        @NotNull
        Long version,

        @NotBlank
        String dictName,

        @NotBlank
        String dictType,

        String business,

        @Min(0) @Max(1)
        Integer status,

        String remark
) {
}
