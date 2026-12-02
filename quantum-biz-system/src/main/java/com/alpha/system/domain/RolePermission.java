package com.alpha.system.domain;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 角色与其菜单权限标识的一行投影，用于批量委派校验。
 */
@Data
@Accessors(chain = true)
public class RolePermission {

    private Long roleId;

    private String perms;
}
