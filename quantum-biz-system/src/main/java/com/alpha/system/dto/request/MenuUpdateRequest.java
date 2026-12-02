package com.alpha.system.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.io.Serial;
import java.io.Serializable;

/**
 * 菜单更新请求
 */
public record MenuUpdateRequest(
        /**
         * 菜单ID
         */
        @NotNull(message = "菜单ID不能为空")
        Long id,

        /**
         * 乐观锁版本号
         */
        @NotNull(message = "菜单版本号不能为空")
        Long version,

        /**
         * 父菜单ID
         */
        Long parentId,

        /**
         * 菜单名称
         */
        @NotBlank(message = "菜单名称不能为空")
        @Size(max = 50, message = "菜单名称长度不能超过50个字符")
        String menuName,

        /**
         * 显示顺序
         */
        Integer orderNum,

        /**
         * 路由地址
         */
        @Size(max = 200, message = "路由地址长度不能超过200个字符")
        String path,

        /**
         * 组件路径
         */
        @Size(max = 200, message = "组件路径长度不能超过200个字符")
        String component,

        /**
         * 路由参数
         */
        String queryParam,

        /**
         * 是否为外链（0-否 1-是）
         */
        Integer isFrame,

        /**
         * 是否缓存（0-不缓存 1-缓存）
         */
        Integer isCache,

        /**
         * 菜单类型（M-目录 C-菜单 F-按钮）
         */
        @NotBlank(message = "菜单类型不能为空")
        String menuType,

        /**
         * 是否显示（0-隐藏 1-显示）
         */
        Integer visible,

        /**
         * 权限标识
         */
        @Size(max = 100, message = "权限标识长度不能超过100个字符")
        String perms,

        /**
         * 菜单图标
         */
        String icon,

        /**
         * 状态（0-禁用 1-正常）
         */
        Integer status,

        /**
         * 备注
         */
        String remark
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
