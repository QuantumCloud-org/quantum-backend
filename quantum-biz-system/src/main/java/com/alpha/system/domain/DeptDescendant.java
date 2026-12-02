package com.alpha.system.domain;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 部门子树的一行投影：deptId 是 ancestorId 自身或其后代。
 */
@Data
@Accessors(chain = true)
public class DeptDescendant {

    private Long ancestorId;

    private Long deptId;
}
