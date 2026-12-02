package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.io.Serial;
import java.io.Serializable;

/**
 * 部门更新请求
 */
public record DeptUpdateRequest(
        /**
         * 部门ID
         */
        @NotNull(message = "部门ID不能为空")
        Long id,

        /**
         * 乐观锁版本号
         */
        @NotNull(message = "部门版本号不能为空")
        Long version,

        /**
         * 父部门ID
         */
        Long parentId,

        /**
         * 部门名称
         */
        @NotBlank(message = "部门名称不能为空")
        @Size(max = 50, message = "部门名称长度不能超过50个字符")
        String deptName,

        /**
         * 显示顺序
         */
        Integer orderNum,

        /**
         * 负责人
         */
        @Size(max = 20, message = "负责人长度不能超过20个字符")
        String leader,

        /**
         * 联系电话
         */
        @Pattern(regexp = "^1[3-9]\\d{9}$", message = "联系电话格式不正确")
        String phone,

        /**
         * 邮箱
         */
        @Pattern(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", message = "邮箱格式不正确")
        String email,

        /**
         * 状态（0-禁用 1-正常）
         */
        Integer status
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
