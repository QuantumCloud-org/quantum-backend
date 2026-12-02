package com.alpha.system.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record DictDataUpdateRequest(
        @NotNull
        Long id,

        @NotNull
        Long version,

        @NotBlank
        String dictType,

        @NotBlank
        String dictLabel,

        @NotBlank
        String dictValue,

        Integer dictSort,

        String cssClass,

        String listClass,

        @Pattern(regexp = "[YN]")
        String isDefault,

        @Min(0) @Max(1)
        Integer status,

        String remark
) {
}
