package com.alpha.system.dto.request;


import java.io.Serial;
import java.io.Serializable;

/**
 * 部门查询参数
 */
public record DeptQuery(
        /**
         * 部门名称
         */
        String deptName,

        /**
         * 状态（0-禁用 1-正常）
         */
        Integer status
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
