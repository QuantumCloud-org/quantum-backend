package com.alpha.system.support;

import com.alpha.orm.interceptor.DataPermissionInterceptor;
import com.mybatisflex.core.query.QueryColumn;
import com.mybatisflex.core.query.QueryWrapper;

import static com.alpha.system.domain.table.SysUserTableDef.SYS_USER;

/**
 * 为没有 dept_id 列的表（日志、文件、角色）套用数据权限：
 * 把 @DataScope 条件落到 sys_user 子查询上，再按归属用户列过滤。
 * <p>
 * 调用方的 @DataScope 须声明 {@code userField = "id"}，deptField 保持默认 dept_id，
 * 两者都指向子查询里的 sys_user 列。
 */
public final class VisibleUsers {

    private VisibleUsers() {
    }

    /**
     * @param query   主查询
     * @param owner   主表中记录归属用户的列
     * @param userKey owner 对应的 sys_user 列（id 或 username）
     */
    public static void restrict(QueryWrapper query, QueryColumn owner, QueryColumn userKey) {
        QueryWrapper visible = QueryWrapper.create().select(userKey).from(SYS_USER);
        if (DataPermissionInterceptor.applyDataScope(visible, "")) {
            query.and(owner.in(visible));
        }
    }
}
