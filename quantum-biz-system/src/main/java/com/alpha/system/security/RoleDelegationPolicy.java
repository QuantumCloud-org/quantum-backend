package com.alpha.system.security;

import com.alpha.framework.constant.CommonConstants;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.orm.interceptor.DataPermissionInterceptor;
import com.alpha.orm.permission.DataScope;
import com.alpha.system.domain.DeptDescendant;
import com.alpha.system.domain.RolePermission;
import com.alpha.system.domain.SysMenu;
import com.alpha.system.domain.SysRole;
import com.alpha.system.domain.SysRoleDept;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleMapper;
import com.mybatisflex.core.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.alpha.system.domain.table.SysRoleTableDef.SYS_ROLE;

@Component
@RequiredArgsConstructor
public class RoleDelegationPolicy {

    private final SysRoleMapper roles;
    private final SysMenuMapper menus;
    private final SysDeptMapper departments;

    /**
     * @param retained 目标用户已持有的角色：不要求在操作者数据范围内（编辑时前端会原样回传），其余委派规则照常校验
     */
    @DataScope
    public void checkAssignment(List<Long> roleIds, Long targetDepartment, Collection<Long> retained) {
        if (roleIds == null || roleIds.isEmpty()) {
            return;
        }
        prepareAssignments(roleIds, targetDepartment == null ? List.of() : List.of(targetDepartment))
                .check(roleIds, targetDepartment, retained);
    }

    /**
     * 一次性加载一批委派校验所需的角色、权限、自定义部门与目标部门子树，
     * 之后逐行 {@link Assignments#check} 只在内存判断；查询次数与行数、角色数无关。
     * 未登录或超管时不查询，未登录的错误仍在逐行 check 时抛出。
     * 另记下其中启用且落在操作者数据范围内的角色（与角色列表一致）；新增分配只能取这些角色。
     */
    @DataScope
    public Assignments prepareAssignments(Collection<Long> roleIds, Collection<Long> targetDepartments) {
        LoginUser actor = UserContext.getUser();
        var ids = roleIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (actor == null || actor.isAdmin() || ids.isEmpty()) {
            return new Assignments(Map.of(), Set.of(), Map.of(), Map.of(), Map.of());
        }
        Map<Long, SysRole> loaded = roles.selectListByIds(ids).stream()
                .collect(Collectors.toMap(SysRole::getId, Function.identity()));
        QueryWrapper inScope = QueryWrapper.create().select(SYS_ROLE.ID)
                .where(SYS_ROLE.ID.in(ids)).and(SYS_ROLE.STATUS.eq(CommonConstants.STATUS_NORMAL));
        DataPermissionInterceptor.applyDataScope(inScope, "");
        Set<Long> visible = roles.selectListByQuery(inScope).stream().map(SysRole::getId).collect(Collectors.toSet());
        Map<Long, Set<String>> permissions = roles.selectRolePermissions(ids).stream()
                .collect(Collectors.groupingBy(RolePermission::getRoleId, Collectors.mapping(RolePermission::getPerms, Collectors.toSet())));
        var custom = idsWithScope(loaded, DataScopeType.CUSTOM);
        Map<Long, Set<Long>> customDepartments = custom.isEmpty() ? Map.of() : departments.selectRoleDepts(custom).stream()
                .collect(Collectors.groupingBy(SysRoleDept::getRoleId, Collectors.mapping(SysRoleDept::getDeptId, Collectors.toSet())));
        var targets = targetDepartments.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        boolean needsTree = !idsWithScope(loaded, DataScopeType.DEPT_AND_CHILD).isEmpty() && !targets.isEmpty();
        Map<Long, Set<Long>> subtrees = needsTree ? departments.selectDescendants(targets).stream()
                .collect(Collectors.groupingBy(DeptDescendant::getAncestorId, Collectors.mapping(DeptDescendant::getDeptId, Collectors.toSet())))
                : Map.of();
        return new Assignments(loaded, visible, permissions, customDepartments, subtrees);
    }

    private static Set<Long> idsWithScope(Map<Long, SysRole> loaded, DataScopeType scope) {
        return loaded.values().stream()
                .filter(role -> DataScopeType.fromCode(role.getDataScope()) == scope)
                .map(SysRole::getId)
                .collect(Collectors.toSet());
    }

    /**
     * 预加载后的委派校验；与逐次查询版本判定一致。
     */
    public record Assignments(Map<Long, SysRole> roles, Set<Long> visible, Map<Long, Set<String>> permissions,
                              Map<Long, Set<Long>> customDepartments, Map<Long, Set<Long>> subtrees) {

        /** {@code retained} 中的角色免数据范围检查，见 {@link RoleDelegationPolicy#checkAssignment(List, Long, Collection)}。 */
        public void check(List<Long> roleIds, Long targetDepartment, Collection<Long> retained) {
            if (roleIds == null || roleIds.isEmpty()) {
                return;
            }
            LoginUser actor = actor();
            if (actor.isAdmin()) {
                return;
            }
            var ids = new HashSet<>(roleIds);
            if (ids.contains(null) || !roles.keySet().containsAll(ids)) {
                throw denied();
            }
            if (ids.stream().anyMatch(id -> !visible.contains(id) && !retained.contains(id))) {
                throw denied();
            }
            ids.forEach(id -> checkPermissions(actor, permissions.getOrDefault(id, Set.of())));
            for (Long id : ids) {
                SysRole role = roles.get(id);
                checkRole(actor, role);
                switch (DataScopeType.fromCode(role.getDataScope())) {
                    case DEPT -> checkDepartment(actor, targetDepartment);
                    case DEPT_AND_CHILD -> {
                        checkDepartment(actor, targetDepartment);
                        subtrees.getOrDefault(targetDepartment, Set.of()).forEach(dept -> checkDepartment(actor, dept));
                    }
                    case CUSTOM -> customDepartments.getOrDefault(id, Set.of()).forEach(dept -> checkDepartment(actor, dept));
                    default -> { }
                }
            }
        }
    }

    public void checkDefinition(SysRole role, List<Long> menuIds, List<Long> departmentIds) {
        LoginUser actor = actor();
        if (actor.isAdmin()) {
            return;
        }
        checkRole(actor, role);
        if (role.getId() != null) {
            checkPermissions(actor, roles.selectDelegatedPermissions(List.of(role.getId())));
        }
        if (menuIds != null && !menuIds.isEmpty()) {
            var ids = new HashSet<>(menuIds);
            if (ids.contains(null)) {
                throw denied();
            }
            var selected = menus.selectListByIds(ids);
            if (selected.size() != ids.size()) {
                throw denied();
            }
            checkPermissions(actor, selected.stream().map(SysMenu::getPerms).filter(Objects::nonNull).toList());
        }
        switch (DataScopeType.fromCode(role.getDataScope())) {
            case DEPT, DEPT_AND_CHILD -> {
                // A role definition can apply to users in any department.
                if (DataScopeType.fromCode(actor.getDataScope()) != DataScopeType.ALL) {
                    throw denied();
                }
            }
            case CUSTOM -> {
                Collection<Long> ids = departmentIds;
                if (ids == null && role.getId() != null) {
                    ids = departments.selectDeptIdsByRoleId(role.getId());
                }
                if (ids != null) {
                    ids.forEach(id -> checkDepartment(actor, id));
                }
            }
            case SELF -> { }
            default -> throw denied();
        }
    }

    /**
     * 批量版 checkDefinition(role, null, null)：一次加载这些已存在角色的权限与自定义部门，
     * 之后按调用方顺序逐个 {@link Definitions#check}，判定与逐个调用一致。
     */
    public Definitions prepareDefinitions(Collection<SysRole> existing) {
        LoginUser actor = UserContext.getUser();
        var ids = existing.stream().map(SysRole::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (actor == null || actor.isAdmin() || ids.isEmpty()) {
            return new Definitions(Map.of(), Map.of());
        }
        Map<Long, Set<String>> permissions = roles.selectRolePermissions(ids).stream()
                .collect(Collectors.groupingBy(RolePermission::getRoleId, Collectors.mapping(RolePermission::getPerms, Collectors.toSet())));
        var custom = existing.stream().filter(role -> DataScopeType.fromCode(role.getDataScope()) == DataScopeType.CUSTOM)
                .map(SysRole::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Set<Long>> customDepartments = custom.isEmpty() ? Map.of() : departments.selectRoleDepts(custom).stream()
                .collect(Collectors.groupingBy(SysRoleDept::getRoleId, Collectors.mapping(SysRoleDept::getDeptId, Collectors.toSet())));
        return new Definitions(permissions, customDepartments);
    }

    public record Definitions(Map<Long, Set<String>> permissions, Map<Long, Set<Long>> customDepartments) {

        public void check(SysRole role) {
            LoginUser actor = actor();
            if (actor.isAdmin()) {
                return;
            }
            checkRole(actor, role);
            if (role.getId() != null) {
                checkPermissions(actor, permissions.getOrDefault(role.getId(), Set.of()));
            }
            switch (DataScopeType.fromCode(role.getDataScope())) {
                case DEPT, DEPT_AND_CHILD -> {
                    if (DataScopeType.fromCode(actor.getDataScope()) != DataScopeType.ALL) {
                        throw denied();
                    }
                }
                case CUSTOM -> {
                    if (role.getId() != null) {
                        customDepartments.getOrDefault(role.getId(), Set.of()).forEach(id -> checkDepartment(actor, id));
                    }
                }
                case SELF -> { }
                default -> throw denied();
            }
        }
    }

    public static boolean canAccessDepartment(LoginUser actor, Long department) {
        return switch (DataScopeType.fromCode(actor.getDataScope())) {
            case ALL -> true;
            case DEPT -> department != null && department.equals(actor.getDeptId());
            case CUSTOM, DEPT_AND_CHILD -> department != null && actor.getDeptIds() != null
                    && actor.getDeptIds().contains(department);
            default -> false;
        };
    }

    private static LoginUser actor() {
        LoginUser user = UserContext.getUser();
        if (user == null) {
            throw new BizException(ResultCode.UNAUTHORIZED);
        }
        return user;
    }

    private static void checkRole(LoginUser actor, SysRole role) {
        if (!actor.isAdmin() && (CommonConstants.SUPER_ADMIN_ID.equals(role.getId())
                || CommonConstants.SUPER_ADMIN_ROLE.equals(role.getRoleKey())
                || DataScopeType.fromCode(role.getDataScope()) == DataScopeType.ALL)) {
            throw denied();
        }
    }

    private static void checkPermissions(LoginUser actor, Collection<String> permissions) {
        if (permissions.stream().filter(permission -> !permission.isBlank()).anyMatch(permission -> !actor.hasPermission(permission))) {
            throw denied();
        }
    }

    private static void checkDepartment(LoginUser actor, Long department) {
        if (!canAccessDepartment(actor, department)) {
            throw denied();
        }
    }

    private static BizException denied() {
        return new BizException(ResultCode.ACCESS_DENIED, "无权委派该角色、权限或部门");
    }
}
