package com.alpha.orm.interceptor;

import com.alpha.orm.context.DataPermissionContext;
import com.alpha.orm.enums.DataScopeType;
import com.mybatisflex.core.query.QueryColumn;
import com.mybatisflex.core.query.QueryWrapper;

import java.util.Set;

/**
 * 数据权限工具
 * <p>
 * 配合 @DataScope 注解和 DataScopeAspect 切面使用。
 * Aspect 负责将数据权限上下文写入 ThreadLocal，
 * 业务代码在构建 QueryWrapper 后调用 applyDataScope() 注入条件。
 * <p>
 * 使用示例：
 * <pre>
 * QueryWrapper wrapper = QueryWrapper.create().from(SYS_USER);
 * DataPermissionInterceptor.applyDataScope(wrapper, "u");
 * </pre>
 */
public class DataPermissionInterceptor {

    private static final String DENY = "1 = 0";

    private DataPermissionInterceptor() {}

    /**
     * 将数据权限条件注入 QueryWrapper
     *
     * @param queryWrapper 查询条件
     * @param tableAlias   表别名（为空时回退到 @DataScope 上下文中的 tableAlias）
     * @return 是否注入了过滤条件（仅 ALL 时为 false）
     */
    public static boolean applyDataScope(QueryWrapper queryWrapper, String tableAlias) {
        DataPermissionContext.DataPermission permission = DataPermissionContext.get();
        if (permission == null) {
            // 无上下文说明绕过了 @DataScope 切面（如类内自调用）— fail-closed；
            // 超管与 SystemDataScope 逃生门由切面显式注入 ALL，不走这里
            queryWrapper.and(DENY);
            return true;
        }
        if (permission.getDataScopeType() == DataScopeType.ALL) {
            return false;
        }

        String resolvedAlias = resolveTableAlias(tableAlias, permission);
        QueryColumn deptColumn = column(resolvedAlias, permission.getDeptField());
        QueryColumn userColumn = column(resolvedAlias, permission.getUserField());

        switch (permission.getDataScopeType()) {
            case DEPT -> {
                if (permission.getDeptId() != null) {
                    queryWrapper.and(deptColumn.eq(permission.getDeptId()));
                } else {
                    // 无本部门 — fail-closed: 与 DEPT_AND_CHILD/CUSTOM 的兜底语义对称
                    queryWrapper.and(DENY);
                }
            }
            case DEPT_AND_CHILD, CUSTOM -> {
                Set<Long> deptIds = permission.getDeptIds();
                if (deptIds != null && !deptIds.isEmpty()) {
                    queryWrapper.and(deptColumn.in(deptIds));
                } else if (permission.getDeptId() != null) {
                    // fallback: 没有部门集合时退化为本部门过滤，保证 fail-closed
                    queryWrapper.and(deptColumn.eq(permission.getDeptId()));
                } else {
                    // 既无部门集合也无本部门 — fail-closed: 添加恒假条件阻止返回数据
                    queryWrapper.and(DENY);
                }
            }
            case SELF -> {
                Object self = permission.isMatchUsername() ? permission.getUsername() : permission.getUserId();
                if (self != null) {
                    queryWrapper.and(userColumn.eq(self));
                } else {
                    // 无用户 ID — fail-closed: 触达即拒绝而非静默放行
                    queryWrapper.and(DENY);
                }
            }
            case DENY_ALL -> queryWrapper.and(DENY);
            // fail-closed 兜底：未来枚举新增值若漏加 case，默认拒绝而非静默放行
            // （ALL 已在方法开头 early-return，不会落到这里）
            default -> queryWrapper.and(DENY);
        }
        return true;
    }

    private static QueryColumn column(String tableAlias, String field) {
        return tableAlias.isEmpty() ? new QueryColumn(field) : new QueryColumn(tableAlias, field);
    }

    private static String resolveTableAlias(String tableAlias, DataPermissionContext.DataPermission permission) {
        if (tableAlias != null && !tableAlias.isBlank()) {
            return tableAlias.trim();
        }
        String contextAlias = permission.getTableAlias();
        return contextAlias == null ? "" : contextAlias.trim();
    }
}
