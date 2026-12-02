package com.alpha.system.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 角色创建请求
 */
public record RoleCreateRequest(
        /**
         * 角色名称
         */
        @NotBlank(message = "角色名称不能为空")
        @Size(max = 30, message = "角色名称长度不能超过30个字符")
        String roleName,

        /**
         * 角色标识
         */
        @NotBlank(message = "角色标识不能为空")
        @Size(max = 100, message = "角色标识长度不能超过100个字符")
        String roleKey,

        /**
         * 显示顺序
         */
        Integer orderNum,

        /**
         * 数据权限（1-全部 2-本部门 3-本部门及子部门 4-自定义 5-仅本人）
         */
        @Min(value = 1, message = "数据权限范围无效，仅支持1-5")
        @Max(value = 5, message = "数据权限范围无效，仅支持1-5")
        Integer dataScope,

        /**
         * 状态（0-禁用 1-正常）
         */
        Integer status,

        /**
         * 备注
         */
        String remark,

        /**
         * 菜单ID列表
         */
        List<Long> menuIds,

        /**
         * 部门ID列表
         */
        List<Long> deptIds
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
