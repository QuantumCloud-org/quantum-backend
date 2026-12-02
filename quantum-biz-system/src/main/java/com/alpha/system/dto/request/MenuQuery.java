package com.alpha.system.dto.request;


import java.io.Serial;
import java.io.Serializable;

/**
 * 菜单查询参数
 */
public record MenuQuery(
        /**
         * 菜单名称
         */
        String menuName,

        /**
         * 状态（0-禁用 1-正常）
         */
        Integer status,

        /**
         * 是否显示（0-隐藏 1-显示）
         */
        Integer visible
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
