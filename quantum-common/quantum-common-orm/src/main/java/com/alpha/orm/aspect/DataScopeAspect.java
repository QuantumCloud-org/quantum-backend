package com.alpha.orm.aspect;

import com.alpha.orm.context.DataPermissionContext;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.orm.permission.DataScope;
import com.alpha.orm.permission.SystemDataScopeContext;
import com.alpha.framework.context.UserContext;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Set;

/**
 * 数据权限切面
 * <p>
 * 负责在方法执行前将数据权限上下文写入 ThreadLocal，方法执行后清理。
 * 业务代码需在构建 QueryWrapper 后显式调用
 * {@code DataPermissionInterceptor.applyDataScope(wrapper, alias)} 注入条件。
 * <pre>
 * {@code @DataScope(type = DataScopeType.DEPT_AND_CHILD)}
 * public List<SysUser> selectUserList(UserQuery query) {
 *     QueryWrapper wrapper = buildQueryWrapper(query);
 *     DataPermissionInterceptor.applyDataScope(wrapper, "");
 *     return list(wrapper);
 * }
 * </pre>
 * <p>
 * 工作原理：
 * 1. 切面在方法执行前设置 DataPermissionContext
 * 2. 业务代码调用 DataPermissionInterceptor.applyDataScope() 读取上下文并注入 QueryWrapper 条件
 * 3. 切面在方法执行后恢复外层 DataPermissionContext（无外层时清理）
 */
@Slf4j
@Aspect
@Order(2)
@Component
public class DataScopeAspect {

    @Pointcut("@annotation(com.alpha.orm.permission.DataScope)")
    public void dataScopePointCut() {
    }

    /**
     * 嵌套的 @DataScope 调用结束后恢复外层上下文，而不是直接清空，
     * 否则外层方法在内层调用之后的查询会丢失数据权限。
     */
    @Around("dataScopePointCut()")
    public Object around(ProceedingJoinPoint point) throws Throwable {
        DataPermissionContext.DataPermission previous = DataPermissionContext.get();
        before(point);
        try {
            return point.proceed();
        } finally {
            if (previous == null) {
                DataPermissionContext.clear();
            } else {
                DataPermissionContext.set(previous);
            }
        }
    }

    public void before(JoinPoint point) {
        DataScope scope = getDataScope(point);
        if (scope == null) {
            return;
        }

        // ① 系统级逃生门激活（定时任务 / 系统内部调用显式声明）—— 注入 ALL + 审计
        if (SystemDataScopeContext.isActive()) {
            DataPermissionContext.DataPermission permission = new DataPermissionContext.DataPermission();
            permission.setDataScopeType(DataScopeType.ALL);
            DataPermissionContext.set(permission);
            log.info("数据权限：系统级逃生门激活，注入 ALL | Method: {}", point.getSignature());
            return;
        }

        Long userId = UserContext.getUserId();
        // ② 无用户上下文（未登录 / 非 servlet 入口无认证前置）—— fail-closed 注入 DENY_ALL
        if (userId == null) {
            DataPermissionContext.DataPermission permission = new DataPermissionContext.DataPermission();
            permission.setDataScopeType(DataScopeType.DENY_ALL);
            DataPermissionContext.set(permission);
            log.warn("数据权限：无用户上下文，fail-closed 注入 DENY_ALL | Method: {}", point.getSignature());
            return;
        }

        // ③ 管理员跳过数据权限
        if (UserContext.isAdmin()) {
            DataPermissionContext.DataPermission permission = new DataPermissionContext.DataPermission();
            permission.setUserId(userId);
            permission.setDataScopeType(DataScopeType.ALL);
            DataPermissionContext.set(permission);
            return;
        }

        // 构建数据权限
        DataPermissionContext.DataPermission permission = buildPermission(userId, scope);
        DataPermissionContext.set(permission);

        log.debug("数据权限设置 | User: {} | Type: {} | DeptId: {} | DeptIds: {}",
                userId, permission.getDataScopeType(),
                permission.getDeptId(), permission.getDeptIds());
    }

    /**
     * 构建数据权限
     */
    private DataPermissionContext.DataPermission buildPermission(Long userId, DataScope scope) {
        DataPermissionContext.DataPermission permission = new DataPermissionContext.DataPermission();
        permission.setUserId(userId);
        permission.setUsername(UserContext.getUsername());
        permission.setDeptId(UserContext.getDeptId());
        permission.setDeptField(scope.deptField());
        permission.setUserField(scope.userField());
        permission.setMatchUsername(scope.matchUsername());
        permission.setTableAlias(scope.tableAlias());

        // 确定数据权限类型
        DataScopeType scopeType = scope.type();
        if (scopeType == DataScopeType.DEFAULT) {
            // 使用用户配置的数据权限
            Integer dataScope = UserContext.getDataScope();
            scopeType = DataScopeType.fromCode(dataScope);
        }
        permission.setDataScopeType(scopeType);

        // 设置部门 ID 集合（从 UserContext 获取，登录时已计算好）
        Set<Long> deptIds = UserContext.getDeptIds();
        if (deptIds != null && !deptIds.isEmpty()) {
            permission.setDeptIds(deptIds);
        }

        return permission;
    }

    private DataScope getDataScope(JoinPoint point) {
        MethodSignature signature = (MethodSignature) point.getSignature();
        Method method = signature.getMethod();
        return AnnotationUtils.findAnnotation(method, DataScope.class);
    }
}